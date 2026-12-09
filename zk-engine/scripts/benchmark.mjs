import { execFileSync } from "node:child_process";
import crypto from "node:crypto";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import { fileURLToPath } from "node:url";
import { buildPoseidon } from "circomlibjs";
import * as snarkjs from "snarkjs";

const __filename = fileURLToPath(import.meta.url);
const __dirname = path.dirname(__filename);
const ROOT_DIR = path.resolve(__dirname, "..");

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

function sha256Field248(input) {
    const hash = crypto.createHash("sha256").update(input, "utf8").digest();
    hash[0] = 0;
    return BigInt("0x" + hash.toString("hex"));
}

async function buildWitness(poseidon, depth, customerCount) {
    const F = poseidon.F;
    const h5 = (a, b, c, d, e) => F.toObject(poseidon([a, b, c, d, e]));
    const nLeaves = 1 << depth;
    const snapshotIdField = sha256Field248("65ae1ae3-f97f-4cee-8aee-25c4d792416f");
    const attestationDigestField = sha256Field248("bank-attestation-digest-bench");
    const emptyHash = h5(2n, snapshotIdField, 0n, 0n, 0n);

    const leafAccountField = [];
    const leafBalance = [];
    const leafSalt = [];
    const isCustomer = [];
    let levelNodes = [];
    let totalLiabilities = 0n;

    for (let i = 0; i < nLeaves; i++) {
        if (i < customerCount) {
            const accField = sha256Field248(`acc-${i}`);
            const bal = 1000n;
            const salt = BigInt(i + 123456);
            leafAccountField.push(accField.toString());
            leafBalance.push(bal.toString());
            leafSalt.push(salt.toString());
            isCustomer.push("1");
            levelNodes.push({ hash: h5(1n, snapshotIdField, accField, bal, salt), sum: bal });
            totalLiabilities += bal;
        } else {
            leafAccountField.push("0");
            leafBalance.push("0");
            leafSalt.push("0");
            isCustomer.push("0");
            levelNodes.push({ hash: emptyHash, sum: 0n });
        }
    }

    while (levelNodes.length > 1) {
        const next = [];
        for (let i = 0; i < levelNodes.length / 2; i++) {
            const l = levelNodes[2 * i];
            const r = levelNodes[2 * i + 1];
            next.push({
                hash: h5(3n, l.hash, l.sum, r.hash, r.sum),
                sum: l.sum + r.sum
            });
        }
        levelNodes = next;
    }

    return {
        merkleRoot: levelNodes[0].hash.toString(),
        totalLiabilitiesMinor: totalLiabilities.toString(),
        attestedAssetsMinor: (totalLiabilities + 50000n).toString(),
        snapshotIdField: snapshotIdField.toString(),
        attestationDigestField: attestationDigestField.toString(),
        leafAccountField,
        leafBalance,
        leafSalt,
        isCustomer
    };
}

async function main() {
    const circomBin = resolveCircomBinary();
    const poseidon = await buildPoseidon();
    const baseSrc = fs.readFileSync(path.join(ROOT_DIR, "circuits", "solvency.circom"), "utf8");
    const tmpDir = fs.mkdtempSync(path.join(os.tmpdir(), "solvexa-zk-bench-"));
    const logger = { log: () => {}, info: () => {}, debug: () => {}, warn: () => {}, error: () => {} };

    const depths = [4, 5, 6];
    const results = [];

    for (const depth of depths) {
        const nLeaves = 1 << depth;
        const benchDir = path.join(tmpDir, `d${depth}`);
        fs.mkdirSync(benchDir, { recursive: true });
        const patchedCircom = baseSrc
            .replace(/"\.\.\/node_modules\/circomlib\/circuits\/([^"]+)"/g, (_, file) =>
                `"${path.join(ROOT_DIR, "node_modules", "circomlib", "circuits", file).replace(/\\/g, "/")}"`)
            .replace("component main {public [merkleRoot, totalLiabilitiesMinor, attestedAssetsMinor, snapshotIdField, attestationDigestField]} = SolvencyProof(4);",
                `component main {public [merkleRoot, totalLiabilitiesMinor, attestedAssetsMinor, snapshotIdField, attestationDigestField]} = SolvencyProof(${depth});`);

        const circomFile = path.join(benchDir, "solvency_bench.circom");
        fs.writeFileSync(circomFile, patchedCircom, "utf8");

        const tCompile0 = performance.now();
        execFileSync(circomBin, [circomFile, "--r1cs", "--wasm", "-o", benchDir], { stdio: "pipe" });
        const compileMs = Math.round(performance.now() - tCompile0);

        const r1csPath = path.join(benchDir, "solvency_bench.r1cs");
        const wasmPath = path.join(benchDir, "solvency_bench_js", "solvency_bench.wasm");
        const info = await snarkjs.r1cs.info(r1csPath);
        const minPow = Math.max(12, Math.ceil(Math.log2(info.nConstraints + info.nPubInputs + info.nOutputs + 256)));
        const wasmSizeKb = Math.round((fs.statSync(wasmPath).size / 1024) * 100) / 100;

        const input = await buildWitness(poseidon, depth, nLeaves);
        const wtnsPath = path.join(benchDir, "witness.wtns");
        const tWit0 = performance.now();
        await snarkjs.wtns.calculate(input, wasmPath, wtnsPath);
        const witnessGenMs = Math.round(performance.now() - tWit0);

        let proveMs = null;
        let verifyMs = null;
        let zkeySizeMb = null;
        let proofValid = null;

        if (depth === 4) {
            const zkeyFinal = path.join(ROOT_DIR, "build", "solvency_final.zkey");
            const vkeyPath = path.join(ROOT_DIR, "build", "verification_key.json");
            if (fs.existsSync(zkeyFinal) && fs.existsSync(vkeyPath)) {
                const vkey = JSON.parse(fs.readFileSync(vkeyPath, "utf8"));
                zkeySizeMb = Math.round((fs.statSync(zkeyFinal).size / (1024 * 1024)) * 100) / 100;

                const tProve0 = performance.now();
                const { proof, publicSignals } = await snarkjs.groth16.prove(zkeyFinal, wtnsPath, logger);
                proveMs = Math.round(performance.now() - tProve0);

                const tVer0 = performance.now();
                proofValid = await snarkjs.groth16.verify(vkey, publicSignals, proof, logger);
                verifyMs = Math.round(performance.now() - tVer0);
                if (!proofValid) throw new Error("Verification failed for depth=4");
            }
        }

        const rssMb = Math.round((process.memoryUsage().rss / (1024 * 1024)) * 100) / 100;
        results.push({
            depth,
            maxLeaves: nLeaves,
            privateInputs: nLeaves * 4,
            publicSignals: info.nPubInputs + info.nOutputs,
            nConstraints: info.nConstraints,
            nVars: info.nVars,
            minPowersOfTauPow: minPow,
            wasmSizeKb,
            compileMs,
            witnessGenMs,
            proveMs,
            verifyMs,
            zkeySizeMb,
            proofValid,
            rssMb
        });
    }

    fs.rmSync(tmpDir, { recursive: true, force: true });
    console.log(JSON.stringify({ benchmarkResults: results }, null, 2));
    process.exit(0);
}

main().catch((err) => {
    console.error(err);
    process.exit(1);
});
