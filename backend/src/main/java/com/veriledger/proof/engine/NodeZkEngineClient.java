package com.veriledger.proof.engine;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.veriledger.common.exception.BusinessException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.TimeUnit;

@Component
public class NodeZkEngineClient implements ZkEngineClient {

    private static final Logger log = LoggerFactory.getLogger(NodeZkEngineClient.class);
    private static final long PROCESS_TIMEOUT_SECONDS = 45;

    private final ObjectMapper objectMapper;
    private final String nodeBinary;
    private final String configuredEngineDir;

    public NodeZkEngineClient(
            ObjectMapper objectMapper,
            @Value("${app.zk.node-binary:node}") String nodeBinary,
            @Value("${app.zk.engine-dir:}") String configuredEngineDir) {
        this.objectMapper = objectMapper;
        this.nodeBinary = nodeBinary;
        this.configuredEngineDir = configuredEngineDir;
    }

    @Override
    public Optional<CircuitArtifactsMetadata> loadBuiltArtifacts() {
        Path engineDir = resolveEngineDir();
        if (engineDir == null) {
            return Optional.empty();
        }
        Path metaPath = engineDir.resolve("build").resolve("circuit_metadata.json");
        Path vkeyPath = engineDir.resolve("build").resolve("verification_key.json");
        if (!Files.exists(metaPath) || !Files.exists(vkeyPath)) {
            return Optional.empty();
        }
        try {
            JsonNode meta = objectMapper.readTree(Files.readString(metaPath, StandardCharsets.UTF_8));
            String vkeyJson = Files.readString(vkeyPath, StandardCharsets.UTF_8);
            return Optional.of(new CircuitArtifactsMetadata(
                    meta.path("circuitVersion").asText(),
                    meta.path("vkeyVersion").asText(),
                    meta.path("proofProtocol").asText(),
                    meta.path("publicInputSchemaVersion").asText(),
                    meta.path("treeDepth").asInt(),
                    meta.path("maxLeaves").asInt(),
                    meta.path("vkeySha256").asText(),
                    vkeyJson
            ));
        } catch (IOException ex) {
            throw new IllegalStateException("Failed to read compiled ZK circuit artifacts", ex);
        }
    }

    @Override
    public ProveOutput generateProof(Map<String, Object> witnessInput) {
        Path engineDir = requireEngineDir();
        try {
            String inputJson = objectMapper.writeValueAsString(witnessInput);
            String stdout = runNodeScript(engineDir, "scripts/prove.mjs", inputJson);
            JsonNode root = objectMapper.readTree(stdout);
            String proofJson = objectMapper.writeValueAsString(root.get("proof"));
            List<String> publicSignals = new ArrayList<>();
            for (JsonNode s : root.get("publicSignals")) {
                publicSignals.add(s.asText());
            }
            long timeMs = root.path("generationTimeMs").asLong(0L);
            return new ProveOutput(proofJson, publicSignals, timeMs);
        } catch (IOException ex) {
            throw new BusinessException("ZK proof generation failed: " + ex.getMessage(), HttpStatus.UNPROCESSABLE_ENTITY);
        }
    }

    @Override
    public VerifyOutput verifyProof(String proofJson, List<String> publicSignals, String verificationKeyJson) {
        Path engineDir = requireEngineDir();
        try {
            JsonNode proofNode = objectMapper.readTree(proofJson);
            JsonNode vkeyNode = objectMapper.readTree(verificationKeyJson);
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("proof", proofNode);
            payload.put("publicSignals", publicSignals);
            payload.put("verificationKey", vkeyNode);

            String stdout = runNodeScript(engineDir, "scripts/verify.mjs", objectMapper.writeValueAsString(payload));
            JsonNode root = objectMapper.readTree(stdout);
            return new VerifyOutput(
                    root.path("valid").asBoolean(false),
                    root.path("reason").asText(null)
            );
        } catch (IOException | RuntimeException ex) {
            return new VerifyOutput(false, "Invalid proof payload: " + ex.getMessage());
        }
    }

    private static final int MAX_STREAM_BYTES = 10 * 1024 * 1024;

    private String runNodeScript(Path engineDir, String scriptRelativePath, String stdinJson) {
        ProcessBuilder pb = new ProcessBuilder(nodeBinary, engineDir.resolve(scriptRelativePath).toString());
        pb.directory(engineDir.toFile());
        Process proc = null;
        try {
            proc = pb.start();
            try (OutputStream os = proc.getOutputStream()) {
                os.write(stdinJson.getBytes(StandardCharsets.UTF_8));
                os.flush();
            }

            Process started = proc;
            java.util.concurrent.CompletableFuture<byte[]> stdoutFuture =
                    java.util.concurrent.CompletableFuture.supplyAsync(() -> readStreamBounded(started.getInputStream()));
            java.util.concurrent.CompletableFuture<byte[]> stderrFuture =
                    java.util.concurrent.CompletableFuture.supplyAsync(() -> readStreamBounded(started.getErrorStream()));

            boolean finished = proc.waitFor(PROCESS_TIMEOUT_SECONDS, TimeUnit.SECONDS);
            if (!finished) {
                proc.destroyForcibly();
                throw new BusinessException("ZK engine process timed out after " + PROCESS_TIMEOUT_SECONDS + "s",
                        HttpStatus.SERVICE_UNAVAILABLE);
            }

            byte[] stdoutBytes = stdoutFuture.get(5, TimeUnit.SECONDS);
            byte[] stderrBytes = stderrFuture.get(5, TimeUnit.SECONDS);
            String stdout = new String(stdoutBytes, StandardCharsets.UTF_8);
            String stderr = new String(stderrBytes, StandardCharsets.UTF_8);
            if (proc.exitValue() != 0) {
                String sanitizedStderr = stderr == null ? "" : stderr.replaceAll("[\\r\\n]+", " ").trim();
                if (sanitizedStderr.length() > 240) {
                    sanitizedStderr = sanitizedStderr.substring(0, 240);
                }
                log.warn("ZK engine exited with code {} stderr={}", proc.exitValue(), sanitizedStderr);
                throw new BusinessException("ZK engine exited with code " + proc.exitValue(),
                        HttpStatus.UNPROCESSABLE_ENTITY);
            }
            return stdout;
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            if (proc != null) {
                proc.destroyForcibly();
            }
            throw new BusinessException("Interrupted while running ZK engine", HttpStatus.INTERNAL_SERVER_ERROR);
        } catch (java.util.concurrent.ExecutionException | java.util.concurrent.TimeoutException ex) {
            if (proc != null) {
                proc.destroyForcibly();
            }
            throw new BusinessException("Failed reading output from ZK engine", HttpStatus.SERVICE_UNAVAILABLE);
        } catch (IOException ex) {
            throw new BusinessException("Unable to invoke ZK engine", HttpStatus.SERVICE_UNAVAILABLE);
        }
    }

    private byte[] readStreamBounded(java.io.InputStream is) {
        try (is; java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream()) {
            byte[] buf = new byte[8192];
            int total = 0;
            int read;
            while ((read = is.read(buf)) != -1) {
                int remaining = MAX_STREAM_BYTES - total;
                if (remaining > 0) {
                    int toWrite = Math.min(read, remaining);
                    out.write(buf, 0, toWrite);
                    total += toWrite;
                }
            }
            return out.toByteArray();
        } catch (IOException ex) {
            return new byte[0];
        }
    }

    private Path requireEngineDir() {
        Path dir = resolveEngineDir();
        if (dir == null) {
            throw new BusinessException("ZK engine directory not found", HttpStatus.SERVICE_UNAVAILABLE);
        }
        return dir;
    }

    private Path resolveEngineDir() {
        List<Path> candidates = new ArrayList<>();
        if (configuredEngineDir != null && !configuredEngineDir.isBlank()) {
            candidates.add(Path.of(configuredEngineDir));
        }
        candidates.add(Path.of("zk-engine"));
        candidates.add(Path.of("..", "zk-engine"));
        for (Path p : candidates) {
            Path normalized = p.toAbsolutePath().normalize();
            if (Files.isDirectory(normalized) && Files.exists(normalized.resolve("scripts").resolve("verify.mjs"))) {
                return normalized;
            }
        }
        return null;
    }
}
