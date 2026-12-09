package com.veriledger.proof.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.veriledger.anchoring.dto.AnchorVerificationResponse;
import com.veriledger.anchoring.service.AnchoringService;
import com.veriledger.attestation.entity.AttestationStatus;
import com.veriledger.attestation.entity.BankAttestation;
import com.veriledger.attestation.entity.BankKeyStatus;
import com.veriledger.attestation.entity.BankTrustedKey;
import com.veriledger.attestation.repository.BankAttestationRepository;
import com.veriledger.attestation.repository.BankTrustedKeyRepository;
import com.veriledger.audit.service.AuditService;
import com.veriledger.common.exception.BusinessException;
import com.veriledger.common.exception.ResourceNotFoundException;
import com.veriledger.common.metrics.VeriLedgerMetrics;
import com.veriledger.events.model.KafkaTopics;
import com.veriledger.events.outbox.OutboxService;
import com.veriledger.merkle.crypto.PoseidonBn254;
import com.veriledger.merkle.entity.MerkleLeaf;
import com.veriledger.merkle.entity.MerkleTree;
import com.veriledger.merkle.repository.MerkleLeafRepository;
import com.veriledger.merkle.repository.MerkleTreeRepository;
import com.veriledger.proof.dto.CircuitVersionResponse;
import com.veriledger.proof.dto.ProofRecordResponse;
import com.veriledger.proof.dto.ProofVerificationResponse;
import com.veriledger.proof.dto.VerifySubmittedProofRequest;
import com.veriledger.proof.engine.ZkEngineClient;
import com.veriledger.proof.entity.CircuitVersion;
import com.veriledger.proof.entity.ProofRecord;
import com.veriledger.proof.entity.ProofStatus;
import com.veriledger.proof.entity.ProofVerification;
import com.veriledger.proof.entity.VerificationOutcome;
import com.veriledger.proof.repository.CircuitVersionRepository;
import com.veriledger.proof.repository.ProofRecordRepository;
import com.veriledger.proof.repository.ProofVerificationRepository;
import com.veriledger.redis.DashboardCacheInvalidator;
import com.veriledger.redis.RedisConfig;
import com.veriledger.snapshot.entity.FinancialSnapshot;
import com.veriledger.snapshot.entity.SnapshotReviewStatus;
import com.veriledger.snapshot.entity.SnapshotStatus;
import com.veriledger.snapshot.repository.FinancialSnapshotRepository;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
public class ZkProofServiceImpl implements ZkProofService {

    public static final String DEFAULT_CIRCUIT_VERSION = "SOLVENCY_MST_D4_V1";

    private final FinancialSnapshotRepository snapshotRepository;
    private final MerkleTreeRepository treeRepository;
    private final MerkleLeafRepository leafRepository;
    private final BankAttestationRepository attestationRepository;
    private final BankTrustedKeyRepository bankTrustedKeyRepository;
    private final AnchoringService anchoringService;
    private final CircuitVersionRepository circuitVersionRepository;
    private final ProofRecordRepository proofRecordRepository;
    private final ProofVerificationRepository proofVerificationRepository;
    private final ZkEngineClient zkEngineClient;
    private final AuditService auditService;
    private final OutboxService outboxService;
    private final ObjectMapper objectMapper;
    private final VeriLedgerMetrics metrics;
    private final DashboardCacheInvalidator cacheInvalidator;

    public ZkProofServiceImpl(
            FinancialSnapshotRepository snapshotRepository,
            MerkleTreeRepository treeRepository,
            MerkleLeafRepository leafRepository,
            BankAttestationRepository attestationRepository,
            BankTrustedKeyRepository bankTrustedKeyRepository,
            AnchoringService anchoringService,
            CircuitVersionRepository circuitVersionRepository,
            ProofRecordRepository proofRecordRepository,
            ProofVerificationRepository proofVerificationRepository,
            ZkEngineClient zkEngineClient,
            AuditService auditService,
            OutboxService outboxService,
            ObjectMapper objectMapper,
            VeriLedgerMetrics metrics,
            DashboardCacheInvalidator cacheInvalidator) {
        this.snapshotRepository = snapshotRepository;
        this.treeRepository = treeRepository;
        this.leafRepository = leafRepository;
        this.attestationRepository = attestationRepository;
        this.bankTrustedKeyRepository = bankTrustedKeyRepository;
        this.anchoringService = anchoringService;
        this.circuitVersionRepository = circuitVersionRepository;
        this.proofRecordRepository = proofRecordRepository;
        this.proofVerificationRepository = proofVerificationRepository;
        this.zkEngineClient = zkEngineClient;
        this.auditService = auditService;
        this.outboxService = outboxService;
        this.objectMapper = objectMapper;
        this.metrics = metrics;
        this.cacheInvalidator = cacheInvalidator;
    }

    @Override
    @Transactional(readOnly = true)
    public void validateProofGenerationEligibility(UUID snapshotId) {
        validateProofGenerationInputs(snapshotId);
    }

    @Override
    @Transactional
    public ProofRecordResponse generateSolvencyProof(UUID actorUserId, UUID snapshotId) {
        ValidatedProofInputs inputs = validateProofGenerationInputs(snapshotId);
        FinancialSnapshot snapshot = inputs.snapshot();
        CircuitVersion circuit = inputs.circuit();
        MerkleTree tree = inputs.tree();
        BankAttestation attestation = inputs.attestation();
        List<MerkleLeaf> leaves = inputs.leaves();

        Map<String, Object> witnessInput = buildWitnessInput(snapshot, tree, attestation, leaves);
        ZkEngineClient.ProveOutput proveOut;
        try {
            proveOut = zkEngineClient.generateProof(witnessInput);
        } catch (RuntimeException ex) {
            metrics.recordProofGenerationFailure();
            throw ex;
        }

        if (proveOut.publicSignals() == null || proveOut.publicSignals().size() != 7) {
            metrics.recordProofGenerationFailure();
            throw new BusinessException("Unexpected public signals count from ZK prover",
                    HttpStatus.INTERNAL_SERVER_ERROR);
        }

        ZkEngineClient.VerifyOutput verifyOut = zkEngineClient.verifyProof(
                proveOut.proofJson(), proveOut.publicSignals(), circuit.getVerificationKeyJson()
        );
        if (!verifyOut.valid()) {
            metrics.recordProofGenerationFailure();
            throw new BusinessException("Immediate verification of newly generated proof failed: " + verifyOut.reason(),
                    HttpStatus.INTERNAL_SERVER_ERROR);
        }

        boolean solventSignal = "1".equals(proveOut.publicSignals().get(0));
        boolean mathSolvent = attestation.getAssetAmountMinor() >= snapshot.getTotalLiabilitiesMinor();
        if (solventSignal != mathSolvent) {
            throw new BusinessException("Circuit solvency signal diverged from integer comparison",
                    HttpStatus.INTERNAL_SERVER_ERROR);
        }

        String publicInputsJson = toJson(proveOut.publicSignals());
        String proofHash = computeProofHash(
                proveOut.proofJson(),
                publicInputsJson,
                circuit.getCircuitVersion(),
                circuit.getVkeyVersion()
        );
        ProofStatus proofStatus = solventSignal ? ProofStatus.VERIFIED_SOLVENT : ProofStatus.VERIFIED_NOT_SOLVENT;

        UUID proofId = UUID.randomUUID();
        ProofRecord newRecord = new ProofRecord(
                proofId,
                snapshotId,
                tree.getId(),
                attestation.getId(),
                circuit.getCircuitVersion(),
                circuit.getVkeyVersion(),
                circuit.getProofProtocol(),
                circuit.getPublicInputSchemaVersion(),
                tree.getRootHash(),
                attestation.getAttestationDigest(),
                snapshot.getTotalLiabilitiesMinor(),
                attestation.getAssetAmountMinor(),
                solventSignal,
                proofStatus,
                proveOut.proofJson(),
                publicInputsJson,
                proofHash,
                proveOut.generationTimeMs(),
                actorUserId
        );
        newRecord.pinVkeySha256(circuit.getVkeySha256());
        ProofRecord saved = proofRecordRepository.save(newRecord);

        VerificationOutcome initialOutcome = solventSignal
                ? VerificationOutcome.VERIFIED_SOLVENT
                : VerificationOutcome.VERIFIED_NOT_SOLVENT;
        String initialDetail = solventSignal
                ? "Groth16 proof verified: attested assets cover all committed customer liabilities"
                : "Groth16 proof verified: attested assets are below committed customer liabilities (NOT SOLVENT)";
        proofVerificationRepository.save(new ProofVerification(
                UUID.randomUUID(),
                saved.getId(),
                snapshotId,
                circuit.getCircuitVersion(),
                circuit.getVkeyVersion(),
                initialOutcome,
                true,
                solventSignal,
                initialDetail,
                actorUserId
        ));

        auditService.recordEvent(
                actorUserId,
                "ZK_PROOF_GENERATED",
                "PROOF_RECORD",
                saved.getId(),
                snapshotId.toString(),
                Map.of(
                        "proofId", saved.getId().toString(),
                        "snapshotId", snapshotId.toString(),
                        "attestationId", attestation.getId().toString(),
                        "circuitVersion", circuit.getCircuitVersion(),
                        "vkeyVersion", circuit.getVkeyVersion(),
                        "solvent", solventSignal,
                        "status", proofStatus.name(),
                        "proofHash", proofHash
                )
        );

        outboxService.enqueue(
                "PROOF_RECORD",
                saved.getId(),
                "ZK_PROOF_GENERATED",
                KafkaTopics.PROOF_EVENTS,
                snapshotId.toString(),
                null,
                snapshot.getTotalLiabilitiesMinor(),
                snapshot.getCurrency(),
                Map.of(
                        "proofId", saved.getId().toString(),
                        "snapshotId", snapshotId.toString(),
                        "circuitVersion", circuit.getCircuitVersion(),
                        "vkeyVersion", circuit.getVkeyVersion(),
                        "solvent", solventSignal,
                        "status", proofStatus.name()
                )
        );
        metrics.recordProofGeneration(proveOut.generationTimeMs(), solventSignal);
        metrics.recordProofVerification(initialOutcome.name());
        cacheInvalidator.evictPublishedProofsAfterCommit();

        return ProofRecordResponse.from(saved);
    }

    @Override
    @Transactional(readOnly = true)
    public ProofRecordResponse getProof(UUID proofId) {
        return proofRecordRepository.findById(proofId)
                .map(ProofRecordResponse::from)
                .orElseThrow(() -> new ResourceNotFoundException("Proof record not found"));
    }

    @Override
    @Transactional(readOnly = true)
    public List<ProofRecordResponse> listProofsForSnapshot(UUID snapshotId) {
        return proofRecordRepository.findAllBySnapshotIdOrderByGeneratedAtDesc(snapshotId).stream()
                .map(ProofRecordResponse::from)
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    @Cacheable(cacheNames = RedisConfig.CACHE_CUSTOMER_DASHBOARD, key = "'dashboard:customer:published-proofs'")
    public List<ProofRecordResponse> listPublishedProofs() {
        return proofRecordRepository.findAllByOrderByGeneratedAtDesc().stream()
                .map(ProofRecordResponse::from)
                .collect(Collectors.toCollection(ArrayList::new));
    }

    @Override
    @Transactional
    public ProofVerificationResponse verifyProofById(UUID actorUserId, UUID proofId) {
        ProofRecord proof = proofRecordRepository.findById(proofId)
                .orElseThrow(() -> new ResourceNotFoundException("Proof record not found"));
        List<String> publicSignals = parsePublicSignals(proof.getPublicInputsJson());

        String expectedHash = computeProofHash(
                proof.getProofJson(),
                proof.getPublicInputsJson(),
                proof.getCircuitVersion(),
                proof.getVkeyVersion()
        );
        if (!expectedHash.equalsIgnoreCase(proof.getProofHash())) {
            return persistVerification(
                    actorUserId, proof.getId(), proof.getSnapshotId(),
                    proof.getCircuitVersion(), proof.getVkeyVersion(),
                    VerificationOutcome.INVALID_PROOF, false, false,
                    "Stored proof hash integrity mismatch"
            );
        }

        Optional<BankAttestation> boundAttestation = attestationRepository.findById(proof.getAttestationId());
        return evaluateAndPersistVerification(
                actorUserId,
                proof.getId(),
                proof.getSnapshotId(),
                proof.getCircuitVersion(),
                proof.getVkeyVersion(),
                proof.getVkeySha256(),
                proof.getProofJson(),
                publicSignals,
                boundAttestation.orElse(null)
        );
    }

    @Override
    @Transactional
    public ProofVerificationResponse verifySubmittedProof(UUID actorUserId, VerifySubmittedProofRequest request) {
        Optional<BankAttestation> activeAttestation = attestationRepository
                .findFirstBySnapshotIdAndStatusOrderByVerifiedAtDesc(request.snapshotId(), AttestationStatus.ACCEPTED);
        return evaluateAndPersistVerification(
                actorUserId,
                null,
                request.snapshotId(),
                request.circuitVersion().trim(),
                request.vkeyVersion().trim(),
                request.vkeySha256(),
                request.proofJson(),
                request.publicSignals(),
                activeAttestation.orElse(null)
        );
    }

    @Override
    @Transactional(readOnly = true)
    public List<CircuitVersionResponse> listCircuitVersions() {
        return circuitVersionRepository.findAllByOrderByCreatedAtDesc().stream()
                .map(CircuitVersionResponse::from)
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public List<ProofVerificationResponse> listVerificationsForProof(UUID proofId) {
        return proofVerificationRepository.findAllByProofIdOrderByVerifiedAtDesc(proofId).stream()
                .map(v -> new ProofVerificationResponse(
                        v.getId(),
                        v.getProofId(),
                        v.getSnapshotId(),
                        v.getCircuitVersion(),
                        v.getVkeyVersion(),
                        v.getOutcome(),
                        v.isCryptographicallyValid(),
                        v.isSolvent(),
                        v.getDetails(),
                        v.getVerifiedBy(),
                        v.getVerifiedAt()
                ))
                .toList();
    }

    private ProofVerificationResponse evaluateAndPersistVerification(
            UUID actorUserId,
            UUID proofId,
            UUID snapshotId,
            String circuitVersion,
            String vkeyVersion,
            String expectedVkeySha256,
            String proofJson,
            List<String> publicSignals,
            BankAttestation candidateAttestation) {

        Optional<CircuitVersion> maybeCircuit =
                circuitVersionRepository.findByCircuitVersionAndVkeyVersionAndActiveTrue(circuitVersion, vkeyVersion);
        if (maybeCircuit.isEmpty()) {
            return persistVerification(
                    actorUserId, proofId, snapshotId, circuitVersion, vkeyVersion,
                    VerificationOutcome.INVALID_PROOF, false, false,
                    "Unknown or mismatched circuit/verification key version: " + circuitVersion + " / " + vkeyVersion
            );
        }
        CircuitVersion circuit = maybeCircuit.get();
        if (expectedVkeySha256 != null && !expectedVkeySha256.isBlank()
                && !expectedVkeySha256.equalsIgnoreCase(circuit.getVkeySha256())) {
            return persistVerification(
                    actorUserId, proofId, snapshotId, circuitVersion, vkeyVersion,
                    VerificationOutcome.INVALID_PROOF, false, false,
                    "Verification key SHA-256 mismatch against proof binding"
            );
        }

        if (publicSignals == null || publicSignals.size() != 7) {
            return persistVerification(
                    actorUserId, proofId, snapshotId, circuitVersion, vkeyVersion,
                    VerificationOutcome.INVALID_PROOF, false, false,
                    "Invalid public signals vector length (expected 7)"
            );
        }

        ZkEngineClient.VerifyOutput cryptoCheck = zkEngineClient.verifyProof(
                proofJson, publicSignals, circuit.getVerificationKeyJson()
        );
        if (!cryptoCheck.valid()) {
            return persistVerification(
                    actorUserId, proofId, snapshotId, circuitVersion, vkeyVersion,
                    VerificationOutcome.INVALID_PROOF, false, false,
                    "Groth16 cryptographic proof verification failed"
                            + (cryptoCheck.reason() != null ? ": " + cryptoCheck.reason() : "")
            );
        }

        FinancialSnapshot snapshot = snapshotRepository.findById(snapshotId).orElse(null);
        Optional<MerkleTree> maybeTree = treeRepository.findBySnapshotId(snapshotId);
        if (snapshot == null || maybeTree.isEmpty()) {
            return persistVerification(
                    actorUserId, proofId, snapshotId, circuitVersion, vkeyVersion,
                    VerificationOutcome.INVALID_PROOF, false, false,
                    "Missing committed snapshot or Merkle Sum Tree for proof public inputs"
            );
        }
        MerkleTree tree = maybeTree.get();

        String expectedRootDec = new BigInteger(tree.getRootHash(), 16).toString();
        String expectedLiabilities = String.valueOf(snapshot.getTotalLiabilitiesMinor());
        String expectedSnapshotField = PoseidonBn254.uuidToField(snapshotId).toString();

        if (!expectedRootDec.equals(publicSignals.get(2))
                || !expectedLiabilities.equals(publicSignals.get(3))
                || !expectedSnapshotField.equals(publicSignals.get(5))) {
            return persistVerification(
                    actorUserId, proofId, snapshotId, circuitVersion, vkeyVersion,
                    VerificationOutcome.INVALID_PROOF, false, false,
                    "Proof public inputs do not match committed snapshot or Merkle root"
            );
        }

        Optional<BankTrustedKey> maybeTrustedKey = candidateAttestation == null
                ? Optional.empty()
                : bankTrustedKeyRepository.findByKeyId(candidateAttestation.getKeyId());

        BankKeyStatus effectiveKeyStatus = maybeTrustedKey
                .map(k -> k.effectiveStatusAt(Instant.now()))
                .orElse(null);

        boolean keyTrustedForVerification = effectiveKeyStatus == BankKeyStatus.ACTIVE
                || (effectiveKeyStatus == BankKeyStatus.SUPERSEDED
                && candidateAttestation != null
                && !candidateAttestation.getIssuedAt().isBefore(maybeTrustedKey.get().getValidFrom())
                && !candidateAttestation.getIssuedAt().isAfter(maybeTrustedKey.get().getValidUntil()));

        if (candidateAttestation == null
                || candidateAttestation.getStatus() != AttestationStatus.ACCEPTED
                || !keyTrustedForVerification
                || !candidateAttestation.isAvailable()
                || !candidateAttestation.getExpiresAt().isAfter(Instant.now())) {
            String keyReason = effectiveKeyStatus == BankKeyStatus.COMPROMISED
                    ? "Signing key was marked COMPROMISED"
                    : effectiveKeyStatus == BankKeyStatus.REVOKED
                        ? "Signing key was REVOKED"
                        : "Authenticated active bank asset attestation is missing, revoked, or expired";
            return persistVerification(
                    actorUserId, proofId, snapshotId, circuitVersion, vkeyVersion,
                    VerificationOutcome.MISSING_ATTESTATION, true, false,
                    keyReason
            );
        }

        String expectedAssets = String.valueOf(candidateAttestation.getAssetAmountMinor());
        String expectedAttestDigestField = PoseidonBn254.hexToField248(candidateAttestation.getAttestationDigest()).toString();
        if (!expectedAssets.equals(publicSignals.get(4)) || !expectedAttestDigestField.equals(publicSignals.get(6))) {
            return persistVerification(
                    actorUserId, proofId, snapshotId, circuitVersion, vkeyVersion,
                    VerificationOutcome.MISSING_ATTESTATION, true, false,
                    "Proof attestation binding does not match active accepted bank attestation"
            );
        }

        AnchorVerificationResponse anchorCheck =
                anchoringService.checkSnapshotMerkleAnchor(snapshotId, tree.getRootHash());
        if ((snapshot.getReviewStatus() != SnapshotReviewStatus.APPROVED
                && snapshot.getReviewStatus() != SnapshotReviewStatus.ELIGIBLE_FOR_PROOF)
                || isSnapshotSuperseded(snapshot)
                || !anchorCheck.valid()) {
            return persistVerification(
                    actorUserId, proofId, snapshotId, circuitVersion, vkeyVersion,
                    VerificationOutcome.STALE_SNAPSHOT, true, false,
                    "Financial snapshot is stale, superseded, or external anchor verification failed"
            );
        }

        boolean solventSignal = "1".equals(publicSignals.get(0));
        boolean expectedSolvent = candidateAttestation.getAssetAmountMinor() >= snapshot.getTotalLiabilitiesMinor();
        if (solventSignal != expectedSolvent) {
            return persistVerification(
                    actorUserId, proofId, snapshotId, circuitVersion, vkeyVersion,
                    VerificationOutcome.INVALID_PROOF, false, false,
                    "Solvent public signal inconsistent with committed asset/liability comparison"
            );
        }

        VerificationOutcome outcome = solventSignal
                ? VerificationOutcome.VERIFIED_SOLVENT
                : VerificationOutcome.VERIFIED_NOT_SOLVENT;
        String rotationSuffix = effectiveKeyStatus == BankKeyStatus.SUPERSEDED
                ? " [Historical verification under rotated SUPERSEDED key " + candidateAttestation.getKeyId() + "]"
                : "";
        String detail = (solventSignal
                ? "Verified - Solvent: Groth16 proof, bank attestation, and external anchor all hold"
                : "Verified - Not solvent: Proof is cryptographically valid, but attested assets are below liabilities")
                + rotationSuffix;

        return persistVerification(
                actorUserId, proofId, snapshotId, circuitVersion, vkeyVersion,
                outcome, true, solventSignal, detail
        );
    }

    private ProofVerificationResponse persistVerification(
            UUID actorUserId,
            UUID proofId,
            UUID snapshotId,
            String circuitVersion,
            String vkeyVersion,
            VerificationOutcome outcome,
            boolean cryptographicallyValid,
            boolean solvent,
            String details) {
        UUID persistSnapshotId = (snapshotId != null && snapshotRepository.existsById(snapshotId)) ? snapshotId : null;
        String safeDetails = (persistSnapshotId == null && snapshotId != null)
                ? "[requestedSnapshotId=" + snapshotId + "] " + details
                : details;
        ProofVerification verificationRecord = new ProofVerification(
                UUID.randomUUID(),
                proofId,
                persistSnapshotId,
                circuitVersion,
                vkeyVersion,
                outcome,
                cryptographicallyValid,
                solvent,
                safeDetails.length() > 500 ? safeDetails.substring(0, 500) : safeDetails,
                actorUserId
        );
        circuitVersionRepository.findByCircuitVersionAndVkeyVersionAndActiveTrue(circuitVersion, vkeyVersion)
                .map(CircuitVersion::getVkeySha256)
                .ifPresent(verificationRecord::pinVkeySha256);
        ProofVerification saved = proofVerificationRepository.save(verificationRecord);

        auditService.recordEvent(
                actorUserId,
                "ZK_PROOF_VERIFIED",
                "PROOF_VERIFICATION",
                saved.getId(),
                snapshotId != null ? snapshotId.toString() : saved.getId().toString(),
                Map.of(
                        "verificationId", saved.getId().toString(),
                        "proofId", proofId != null ? proofId.toString() : "external",
                        "outcome", outcome.name(),
                        "cryptographicallyValid", cryptographicallyValid,
                        "solvent", solvent
                )
        );

        outboxService.enqueue(
                "PROOF_VERIFICATION",
                saved.getId(),
                "ZK_PROOF_VERIFIED",
                KafkaTopics.PROOF_EVENTS,
                snapshotId != null ? snapshotId.toString() : saved.getId().toString(),
                null,
                null,
                "INR",
                Map.of(
                        "verificationId", saved.getId().toString(),
                        "outcome", outcome.name(),
                        "cryptographicallyValid", cryptographicallyValid,
                        "solvent", solvent
                )
        );
        metrics.recordProofVerification(outcome.name());

        return new ProofVerificationResponse(
                saved.getId(),
                saved.getProofId(),
                saved.getSnapshotId(),
                saved.getCircuitVersion(),
                saved.getVkeyVersion(),
                saved.getOutcome(),
                saved.isCryptographicallyValid(),
                saved.isSolvent(),
                saved.getDetails(),
                saved.getVerifiedBy(),
                saved.getVerifiedAt()
        );
    }

    private Map<String, Object> buildWitnessInput(
            FinancialSnapshot snapshot,
            MerkleTree tree,
            BankAttestation attestation,
            List<MerkleLeaf> leaves) {
        int n = leaves.size();
        List<String> leafAccountFields = new ArrayList<>(n);
        List<String> leafBalances = new ArrayList<>(n);
        List<String> leafSalts = new ArrayList<>(n);
        List<String> isCustomer = new ArrayList<>(n);

        for (MerkleLeaf leaf : leaves) {
            if (leaf.isEmptyLeaf()) {
                leafAccountFields.add("0");
                leafBalances.add("0");
                leafSalts.add("0");
                isCustomer.add("0");
            } else {
                leafAccountFields.add(PoseidonBn254.uuidToField(leaf.getAccountId()).toString());
                leafBalances.add(String.valueOf(leaf.getBalanceMinor()));
                leafSalts.add(new BigInteger(leaf.getSaltHex(), 16).toString());
                isCustomer.add("1");
            }
        }

        Map<String, Object> witness = new LinkedHashMap<>();
        witness.put("merkleRoot", new BigInteger(tree.getRootHash(), 16).toString());
        witness.put("totalLiabilitiesMinor", String.valueOf(snapshot.getTotalLiabilitiesMinor()));
        witness.put("attestedAssetsMinor", String.valueOf(attestation.getAssetAmountMinor()));
        witness.put("snapshotIdField", PoseidonBn254.uuidToField(snapshot.getId()).toString());
        witness.put("attestationDigestField", PoseidonBn254.hexToField248(attestation.getAttestationDigest()).toString());
        witness.put("leafAccountField", leafAccountFields);
        witness.put("leafBalance", leafBalances);
        witness.put("leafSalt", leafSalts);
        witness.put("isCustomer", isCustomer);
        return witness;
    }

    private boolean isSnapshotSuperseded(FinancialSnapshot snapshot) {
        List<FinancialSnapshot> candidates =
                snapshotRepository.findAllByCurrencyOrderByCreatedAtDesc(snapshot.getCurrency());
        for (FinancialSnapshot other : candidates) {
            if (other.getId().equals(snapshot.getId())) {
                continue;
            }
            boolean otherApproved = other.getStatus() == SnapshotStatus.COMPLETED
                    && other.isReconciliationPassed()
                    && (other.getReviewStatus() == SnapshotReviewStatus.APPROVED
                    || other.getReviewStatus() == SnapshotReviewStatus.ELIGIBLE_FOR_PROOF);
            if (!otherApproved) {
                continue;
            }
            if (snapshot.getId().equals(other.getSupersedesSnapshotId())
                    || other.getCreatedAt().isAfter(snapshot.getCreatedAt())) {
                return true;
            }
        }
        return false;
    }

    private String computeProofHash(String proofJson, String publicInputsJson, String circuitVersion, String vkeyVersion) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            String payload = circuitVersion + "|" + vkeyVersion + "|" + publicInputsJson + "|" + proofJson;
            return HexFormat.of().formatHex(md.digest(payload.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }

    private String toJson(List<String> publicSignals) {
        try {
            return objectMapper.writeValueAsString(publicSignals);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Failed to serialize public signals", ex);
        }
    }

    private List<String> parsePublicSignals(String json) {
        try {
            return objectMapper.readValue(json, new TypeReference<>() {
            });
        } catch (JsonProcessingException ex) {
            return List.of();
        }
    }

    private ValidatedProofInputs validateProofGenerationInputs(UUID snapshotId) {
        FinancialSnapshot snapshot = snapshotRepository.findById(snapshotId)
                .orElseThrow(() -> new ResourceNotFoundException("Snapshot not found"));

        if (snapshot.getStatus() != SnapshotStatus.COMPLETED || !snapshot.isReconciliationPassed()) {
            throw new BusinessException("Snapshot must be COMPLETED and reconciled before generating ZK proof",
                    HttpStatus.UNPROCESSABLE_ENTITY);
        }
        if (snapshot.getReviewStatus() != SnapshotReviewStatus.APPROVED
                && snapshot.getReviewStatus() != SnapshotReviewStatus.ELIGIBLE_FOR_PROOF) {
            throw new BusinessException(
                    "Snapshot must be APPROVED or ELIGIBLE_FOR_PROOF before generating ZK proof (current: "
                            + snapshot.getReviewStatus() + ")",
                    HttpStatus.UNPROCESSABLE_ENTITY);
        }
        if (isSnapshotSuperseded(snapshot)) {
            throw new BusinessException("Snapshot is stale because a newer approved snapshot exists",
                    HttpStatus.CONFLICT);
        }

        CircuitVersion circuit = circuitVersionRepository.findByCircuitVersion(DEFAULT_CIRCUIT_VERSION)
                .filter(CircuitVersion::isActive)
                .orElseThrow(() -> new BusinessException("Active ZK circuit " + DEFAULT_CIRCUIT_VERSION + " is not registered",
                        HttpStatus.SERVICE_UNAVAILABLE));

        MerkleTree tree = treeRepository.findBySnapshotId(snapshotId)
                .orElseThrow(() -> new BusinessException("Merkle Sum Tree must be built before proof generation",
                        HttpStatus.UNPROCESSABLE_ENTITY));
        if (tree.getTreeDepth() != circuit.getTreeDepth() || tree.getLeafCount() != circuit.getMaxLeaves()) {
            throw new BusinessException(
                    "Merkle tree dimensions (depth=" + tree.getTreeDepth() + ", leaves=" + tree.getLeafCount()
                            + ") do not match circuit " + circuit.getCircuitVersion(),
                    HttpStatus.UNPROCESSABLE_ENTITY);
        }
        if (tree.getRootSumMinor() != snapshot.getTotalLiabilitiesMinor()) {
            throw new BusinessException("Merkle root sum does not match snapshot total liabilities",
                    HttpStatus.CONFLICT);
        }

        AnchorVerificationResponse anchorVerification =
                anchoringService.checkSnapshotMerkleAnchor(snapshotId, tree.getRootHash());
        if (!anchorVerification.valid()) {
            throw new BusinessException("External anchor verification failed: " + anchorVerification.message(),
                    HttpStatus.UNPROCESSABLE_ENTITY);
        }

        BankAttestation attestation = attestationRepository
                .findFirstBySnapshotIdAndStatusOrderByVerifiedAtDesc(snapshotId, AttestationStatus.ACCEPTED)
                .orElseThrow(() -> new BusinessException(
                        "Missing ACCEPTED bank asset attestation for snapshot " + snapshotId,
                        HttpStatus.UNPROCESSABLE_ENTITY));

        boolean signingKeyActive = bankTrustedKeyRepository.findByKeyId(attestation.getKeyId())
                .map(k -> k.effectiveStatusAt(Instant.now()) == BankKeyStatus.ACTIVE)
                .orElse(false);
        if (!signingKeyActive) {
            throw new BusinessException("Bank signing key for active attestation is not ACTIVE (expired, superseded, or revoked)",
                    HttpStatus.UNPROCESSABLE_ENTITY);
        }

        if (!attestation.isAvailable() || !attestation.getExpiresAt().isAfter(Instant.now())) {
            throw new BusinessException("Bank asset attestation is unavailable or expired",
                    HttpStatus.UNPROCESSABLE_ENTITY);
        }
        if (!snapshot.getCurrency().equalsIgnoreCase(attestation.getCurrency())) {
            throw new BusinessException("Bank attestation currency does not match snapshot currency",
                    HttpStatus.UNPROCESSABLE_ENTITY);
        }

        List<MerkleLeaf> leaves = leafRepository.findAllByTreeIdOrderByLeafIndexAsc(tree.getId());
        if (leaves.size() != circuit.getMaxLeaves()) {
            throw new BusinessException("Unexpected Merkle leaf count: " + leaves.size(),
                    HttpStatus.UNPROCESSABLE_ENTITY);
        }

        return new ValidatedProofInputs(snapshot, circuit, tree, attestation, leaves);
    }

    private record ValidatedProofInputs(
            FinancialSnapshot snapshot,
            CircuitVersion circuit,
            MerkleTree tree,
            BankAttestation attestation,
            List<MerkleLeaf> leaves
    ) {
    }
}
