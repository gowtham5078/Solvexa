import assert from "node:assert/strict";
import crypto from "node:crypto";
import fs from "node:fs";
import path from "node:path";
import test from "node:test";
import { fileURLToPath } from "node:url";
import { buildPoseidon } from "circomlibjs";
import * as snarkjs from "snarkjs";

const __filename = fileURLToPath(import.meta.url);
const __dirname = path.dirname(__filename);
const BUILD_DIR = path.resolve(__dirname, "..", "build");
const WASM_PATH = path.join(BUILD_DIR, "solvency_js", "solvency.wasm");
const ZKEY_PATH = path.join(BUILD_DIR, "solvency_final.zkey");
const VKEY_PATH = path.join(BUILD_DIR, "verification_key.json");

function sha256Field248(input) {
    const hash = crypto.createHash("sha256").update(input, "utf8").digest();
    hash[0] = 0;
    return BigInt("0x" + hash.toString("hex"));
}

async function buildSampleWitness({ attestedAssetsMinor }) {
    const poseidon = await buildPoseidon();
    const F = poseidon.F;
    const h5 = (a, b, c, d, e) => F.toObject(poseidon([a, b, c, d, e]));

    const snapshotId = "65ae1ae3-f97f-4cee-8aee-25c4d792416f";
    const snapshotIdField = sha256Field248(snapshotId);
    const attestationDigestField = sha256Field248("bank-attestation-digest-v1");

    const accounts = [
        { id: "11111111-1111-1111-1111-111111111111", balance: 450000n, salt: 1234567890123456789n },
        { id: "22222222-2222-2222-2222-222222222222", balance: 200000n, salt: 9876543210987654321n }
    ];

    const emptyHash = h5(2n, snapshotIdField, 0n, 0n, 0n);
    const leafAccountField = [];
    const leafBalance = [];
    const leafSalt = [];
    const isCustomer = [];
    let levelNodes = [];
    let totalLiabilities = 0n;

    for (let i = 0; i < 16; i++) {
        if (i < accounts.length) {
            const acc = accounts[i];
            const accField = sha256Field248(acc.id);
            const leafHash = h5(1n, snapshotIdField, accField, acc.balance, acc.salt);
            leafAccountField.push(accField.toString());
            leafBalance.push(acc.balance.toString());
            leafSalt.push(acc.salt.toString());
            isCustomer.push("1");
            levelNodes.push({ hash: leafHash, sum: acc.balance });
            totalLiabilities += acc.balance;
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
        for (let i = 0; i < levelNodes.length; i += 2) {
            const left = levelNodes[i];
            const right = levelNodes[i + 1];
            next.push({
                hash: h5(3n, left.hash, left.sum, right.hash, right.sum),
                sum: left.sum + right.sum
            });
        }
        levelNodes = next;
    }

    const merkleRoot = levelNodes[0].hash;
    const expectedBinding = h5(
        merkleRoot,
        snapshotIdField,
        BigInt(attestedAssetsMinor),
        totalLiabilities,
        attestationDigestField
    );

    return {
        witness: {
            merkleRoot: merkleRoot.toString(),
            totalLiabilitiesMinor: totalLiabilities.toString(),
            attestedAssetsMinor: BigInt(attestedAssetsMinor).toString(),
            snapshotIdField: snapshotIdField.toString(),
            attestationDigestField: attestationDigestField.toString(),
            leafAccountField,
            leafBalance,
            leafSalt,
            isCustomer
        },
        expectedBinding: expectedBinding.toString()
    };
}

test("Groth16 proves solvency when assets >= liabilities and binds Poseidon Merkle Sum Tree", async () => {
    const vkey = JSON.parse(fs.readFileSync(VKEY_PATH, "utf8"));
    const { witness, expectedBinding } = await buildSampleWitness({ attestedAssetsMinor: 700000n });

    const { proof, publicSignals } = await snarkjs.groth16.fullProve(witness, WASM_PATH, ZKEY_PATH);
    assert.equal(publicSignals[0], "1"); // solvent
    assert.equal(publicSignals[1], expectedBinding); // bindingHash

    const verified = await snarkjs.groth16.verify(vkey, publicSignals, proof);
    assert.equal(verified, true);
});

test("Groth16 proves non-solvency (solvent=0) when assets < liabilities without revealing customer balances", async () => {
    const vkey = JSON.parse(fs.readFileSync(VKEY_PATH, "utf8"));
    const { witness } = await buildSampleWitness({ attestedAssetsMinor: 500000n });

    const { proof, publicSignals } = await snarkjs.groth16.fullProve(witness, WASM_PATH, ZKEY_PATH);
    assert.equal(publicSignals[0], "0"); // not solvent

    const verified = await snarkjs.groth16.verify(vkey, publicSignals, proof);
    assert.equal(verified, true);

    // Flipping public output solvent from 0 -> 1 must fail verification
    const forgedSignals = [...publicSignals];
    forgedSignals[0] = "1";
    const forgedVerified = await snarkjs.groth16.verify(vkey, forgedSignals, proof);
    assert.equal(forgedVerified, false);
});

test("Groth16 verification rejects tampered public inputs or proof elements, and circuit rejects inconsistent witnesses", async () => {
    const vkey = JSON.parse(fs.readFileSync(VKEY_PATH, "utf8"));
    const { witness } = await buildSampleWitness({ attestedAssetsMinor: 700000n });
    const { proof, publicSignals } = await snarkjs.groth16.fullProve(witness, WASM_PATH, ZKEY_PATH);

    // Tampered public totalLiabilitiesMinor
    const tamperedSignals = [...publicSignals];
    tamperedSignals[3] = "649999";
    assert.equal(await snarkjs.groth16.verify(vkey, tamperedSignals, proof), false);

    // Tampered proof point
    const tamperedProof = structuredClone(proof);
    tamperedProof.pi_a[0] = (BigInt(tamperedProof.pi_a[0]) + 1n).toString();
    assert.equal(await snarkjs.groth16.verify(vkey, publicSignals, tamperedProof), false);

    // Witness with inflated liability mismatch must fail circuit constraints
    const badWitness = structuredClone(witness);
    badWitness.leafBalance[0] = "450001";
    await assert.rejects(() => snarkjs.groth16.fullProve(badWitness, WASM_PATH, ZKEY_PATH));
});

test.after(async () => {
    if (globalThis.curve_bn128?.terminate) {
        await globalThis.curve_bn128.terminate();
    }
});
