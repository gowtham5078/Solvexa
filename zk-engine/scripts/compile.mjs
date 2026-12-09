import { execFileSync } from "node:child_process";
import crypto from "node:crypto";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import { fileURLToPath } from "node:url";
import * as snarkjs from "snarkjs";

const __filename = fileURLToPath(import.meta.url);
const __dirname = path.dirname(__filename);
const ROOT_DIR = path.resolve(__dirname, "..");
const CIRCUIT_PATH = path.join(ROOT_DIR, "circuits", "solvency.circom");
const BUILD_DIR = path.join(ROOT_DIR, "build");
const R1CS_PATH = path.join(BUILD_DIR, "solvency.r1cs");
const WASM_PATH = path.join(BUILD_DIR, "solvency_js", "solvency.wasm");
const ZKEY_PATH = path.join(BUILD_DIR, "solvency_final.zkey");
const VKEY_PATH = path.join(BUILD_DIR, "verification_key.json");
const META_PATH = path.join(BUILD_DIR, "circuit_metadata.json");

function resolveCircomBinary() {
    if (process.env.CIRCOM_BIN && fs.existsSync(process.env.CIRCOM_BIN)) {
        return process.env.CIRCOM_BIN;
    }
    const localWin = path.join(os.homedir(), ".local", "tools", "circom", "circom.exe");
    if (fs.existsSync(localWin)) {
        return localWin;
    }
    return "circom";
}

async function main() {
    fs.mkdirSync(BUILD_DIR, { recursive: true });

    const circomBin = resolveCircomBinary();
    console.log(`[zk-engine] Compiling ${CIRCUIT_PATH} using ${circomBin}...`);
    execFileSync(circomBin, [CIRCUIT_PATH, "--r1cs", "--wasm", "--sym", "-o", BUILD_DIR], {
        stdio: "inherit"
    });

    const info = await snarkjs.r1cs.info(R1CS_PATH);
    console.log(`[zk-engine] R1CS compiled: constraints=${info.nConstraints}, wires=${info.nVars}`);

    // Determine power of two needed for Groth16 trusted setup (constraints + public inputs)
    const minPow = Math.max(12, Math.ceil(Math.log2(info.nConstraints + info.nPubInputs + info.nOutputs + 256)));
    const ptau0 = path.join(BUILD_DIR, `pot${minPow}_0000.ptau`);
    const ptau1 = path.join(BUILD_DIR, `pot${minPow}_0001.ptau`);
    const ptauGeneratedFinal = path.join(BUILD_DIR, `pot${minPow}_final.ptau`);
    const zkeyInit = path.join(BUILD_DIR, "solvency_0000.zkey");

    const logger = {
        info: () => {},
        debug: () => {},
        warn: () => {},
        error: (...args) => console.error(...args)
    };

    const cachedPtau = [
        process.env.PTAU_PATH,
        path.join(os.homedir(), ".local", "data", "ptau", `ppot_0080_${minPow}.ptau`),
        path.join(ROOT_DIR, "ptau", `ppot_0080_${minPow}.ptau`)
    ].find((p) => p && fs.existsSync(p));

    let ptauFinal = cachedPtau;
    if (ptauFinal) {
        console.log(`[zk-engine] Using cached Powers of Tau: ${ptauFinal}`);
    } else {
        ptauFinal = ptauGeneratedFinal;
        console.log(`[zk-engine] Running local Powers of Tau (2^${minPow}) ceremony...`);
        await snarkjs.powersOfTau.newAccumulator(
            await snarkjs.curves.getCurveFromName("bn128"),
            minPow,
            ptau0,
            logger
        );
        await snarkjs.powersOfTau.contribute(
            ptau0,
            ptau1,
            "VeriLedger Dev Contributor 1",
            "veriledger-pot-entropy-2026-v1",
            logger
        );
        await snarkjs.powersOfTau.preparePhase2(ptau1, ptauFinal, logger);
    }

    console.log("[zk-engine] Running Groth16 circuit-specific phase 2 setup...");
    await snarkjs.zKey.newZKey(R1CS_PATH, ptauFinal, zkeyInit, logger);
    await snarkjs.zKey.contribute(
        zkeyInit,
        ZKEY_PATH,
        "VeriLedger Solvency V1",
        "veriledger-zkey-entropy-2026-v1",
        logger
    );

    const vkey = await snarkjs.zKey.exportVerificationKey(ZKEY_PATH, logger);
    const vkeyJson = JSON.stringify(vkey, null, 2);
    fs.writeFileSync(VKEY_PATH, vkeyJson, "utf8");

    const vkeySha256 = crypto.createHash("sha256").update(vkeyJson).digest("hex");
    const metadata = {
        circuitVersion: "SOLVENCY_MST_D4_V1",
        vkeyVersion: "GROTH16_BN254_VK_V1",
        proofProtocol: "GROTH16_BN254",
        publicInputSchemaVersion: "SOLVENCY_PUBLIC_V1",
        treeDepth: 4,
        maxLeaves: 16,
        constraints: info.nConstraints,
        vkeySha256,
        wasmPath: WASM_PATH,
        zkeyPath: ZKEY_PATH,
        vkeyPath: VKEY_PATH,
        builtAt: new Date().toISOString()
    };
    fs.writeFileSync(META_PATH, JSON.stringify(metadata, null, 2), "utf8");

    for (const tmp of [ptau0, ptau1, ptauGeneratedFinal, zkeyInit]) {
        if (fs.existsSync(tmp)) {
            fs.rmSync(tmp, { force: true });
        }
    }

    console.log(`[zk-engine] Build complete: vkeySha256=${vkeySha256}`);
    process.exit(0);
}

main().catch((err) => {
    console.error("[zk-engine] Compilation failed:", err);
    process.exit(1);
});
