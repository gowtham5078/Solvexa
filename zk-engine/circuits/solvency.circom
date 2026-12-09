pragma circom 2.0.0;

include "../node_modules/circomlib/circuits/poseidon.circom";
include "../node_modules/circomlib/circuits/bitify.circom";
include "../node_modules/circomlib/circuits/comparators.circom";

/**
 * VeriLedger Solvency Proof Circuit (SOLVENCY_MST_D4_V1)
 *
 * Proves without disclosing individual customer balances that:
 * 1. Every customer leaf commitment matches Poseidon(1, snapshotIdField, accountField, balance, salt)
 *    and padding leaves match Poseidon(2, snapshotIdField, 0, 0, 0) with balance = 0.
 * 2. All customer balances are 62-bit non-negative integers and sum exactly to totalLiabilitiesMinor.
 * 3. Bottom-up Poseidon Merkle Sum Tree reconstruction yields public merkleRoot and totalLiabilitiesMinor.
 * 4. Solvency output `solvent` is 1 iff attestedAssetsMinor >= totalLiabilitiesMinor, backed by a 62-bit
 *    range-constrained subtraction margin.
 * 5. `bindingHash` binds merkleRoot, snapshotIdField, attestedAssetsMinor, totalLiabilitiesMinor, and
 *    attestationDigestField under Poseidon(5).
 */
template SolvencyProof(depth) {
    var nLeaves = 1 << depth;

    // Public inputs
    signal input merkleRoot;
    signal input totalLiabilitiesMinor;
    signal input attestedAssetsMinor;
    signal input snapshotIdField;
    signal input attestationDigestField;

    // Private witness inputs (padded to 2^depth)
    signal input leafAccountField[nLeaves];
    signal input leafBalance[nLeaves];
    signal input leafSalt[nLeaves];
    signal input isCustomer[nLeaves];

    // Public outputs
    signal output solvent;
    signal output bindingHash;

    // 1. Range-check public amounts (62-bit non-negative minor units)
    component assetBits = Num2Bits(62);
    assetBits.in <== attestedAssetsMinor;

    component liabilityBits = Num2Bits(62);
    liabilityBits.in <== totalLiabilitiesMinor;

    // 2. Canonical empty leaf digest for this snapshot
    component emptyHasher = Poseidon(5);
    emptyHasher.inputs[0] <== 2;
    emptyHasher.inputs[1] <== snapshotIdField;
    emptyHasher.inputs[2] <== 0;
    emptyHasher.inputs[3] <== 0;
    emptyHasher.inputs[4] <== 0;

    signal levelHashes[depth + 1][nLeaves];
    signal levelSums[depth + 1][nLeaves];

    component leafBalBits[nLeaves];
    component leafHashers[nLeaves];
    signal runningLiabilitySum[nLeaves + 1];
    runningLiabilitySum[0] <== 0;

    for (var i = 0; i < nLeaves; i++) {
        // Binary flag check
        isCustomer[i] * (1 - isCustomer[i]) === 0;

        // Padding leaves must carry zero balance
        (1 - isCustomer[i]) * leafBalance[i] === 0;

        // Non-negative 62-bit balance range check (prevents finite-field wraparound)
        leafBalBits[i] = Num2Bits(62);
        leafBalBits[i].in <== leafBalance[i];

        leafHashers[i] = Poseidon(5);
        leafHashers[i].inputs[0] <== 1;
        leafHashers[i].inputs[1] <== snapshotIdField;
        leafHashers[i].inputs[2] <== leafAccountField[i];
        leafHashers[i].inputs[3] <== leafBalance[i];
        leafHashers[i].inputs[4] <== leafSalt[i];

        levelHashes[0][i] <== emptyHasher.out + isCustomer[i] * (leafHashers[i].out - emptyHasher.out);
        levelSums[0][i] <== leafBalance[i];
        runningLiabilitySum[i + 1] <== runningLiabilitySum[i] + leafBalance[i];
    }

    // Enforce total liabilities = sum of individual leaf balances
    runningLiabilitySum[nLeaves] === totalLiabilitiesMinor;

    // 3. Reconstruct Poseidon Merkle Sum Tree up to root
    var levelSize = nLeaves;
    component nodeHashers[nLeaves - 1];
    var nodeIdx = 0;

    for (var lvl = 0; lvl < depth; lvl++) {
        levelSize = levelSize >> 1;
        for (var j = 0; j < levelSize; j++) {
            nodeHashers[nodeIdx] = Poseidon(5);
            nodeHashers[nodeIdx].inputs[0] <== 3;
            nodeHashers[nodeIdx].inputs[1] <== levelHashes[lvl][2 * j];
            nodeHashers[nodeIdx].inputs[2] <== levelSums[lvl][2 * j];
            nodeHashers[nodeIdx].inputs[3] <== levelHashes[lvl][2 * j + 1];
            nodeHashers[nodeIdx].inputs[4] <== levelSums[lvl][2 * j + 1];

            levelHashes[lvl + 1][j] <== nodeHashers[nodeIdx].out;
            levelSums[lvl + 1][j] <== levelSums[lvl][2 * j] + levelSums[lvl][2 * j + 1];
            nodeIdx++;
        }
    }

    // Bind Merkle root hash and aggregate sum
    levelHashes[depth][0] === merkleRoot;
    levelSums[depth][0] === totalLiabilitiesMinor;

    // 4. Solvency comparison & range-constrained difference
    component gte = GreaterEqThan(62);
    gte.in[0] <== attestedAssetsMinor;
    gte.in[1] <== totalLiabilitiesMinor;
    solvent <== gte.out;

    signal surplusTerm;
    signal deficitTerm;
    surplusTerm <== solvent * (attestedAssetsMinor - totalLiabilitiesMinor);
    deficitTerm <== (1 - solvent) * (totalLiabilitiesMinor - attestedAssetsMinor);

    signal marginAbs;
    marginAbs <== surplusTerm + deficitTerm;

    component marginBits = Num2Bits(62);
    marginBits.in <== marginAbs;

    // 5. Public binding commitment linking snapshot, Merkle root, assets, liabilities, and attestation digest
    component pubBind = Poseidon(5);
    pubBind.inputs[0] <== merkleRoot;
    pubBind.inputs[1] <== snapshotIdField;
    pubBind.inputs[2] <== attestedAssetsMinor;
    pubBind.inputs[3] <== totalLiabilitiesMinor;
    pubBind.inputs[4] <== attestationDigestField;
    bindingHash <== pubBind.out;
}

component main {public [merkleRoot, totalLiabilitiesMinor, attestedAssetsMinor, snapshotIdField, attestationDigestField]} = SolvencyProof(4);
