import fs from "node:fs";
import path from "node:path";
import { fileURLToPath } from "node:url";
import * as snarkjs from "snarkjs";

const __filename = fileURLToPath(import.meta.url);
const __dirname = path.dirname(__filename);
const DEFAULT_VKEY_PATH = path.resolve(__dirname, "..", "build", "verification_key.json");

async function readInput(argPath) {
    if (argPath) {
        return JSON.parse(fs.readFileSync(argPath, "utf8"));
    }
    const chunks = [];
    for await (const chunk of process.stdin) {
        chunks.push(chunk);
    }
    return JSON.parse(Buffer.concat(chunks).toString("utf8"));
}

async function main() {
    const payload = await readInput(process.argv[2]);
    const vkey = payload.verificationKey
        ? payload.verificationKey
        : JSON.parse(fs.readFileSync(DEFAULT_VKEY_PATH, "utf8"));

    if (!payload.proof || !Array.isArray(payload.publicSignals)) {
        process.stdout.write(JSON.stringify({ valid: false, reason: "Missing proof or publicSignals" }));
        process.exit(0);
    }

    let valid = false;
    try {
        valid = await snarkjs.groth16.verify(vkey, payload.publicSignals, payload.proof);
    } catch (err) {
        process.stdout.write(JSON.stringify({ valid: false, reason: err.message }));
        process.exit(0);
    }

    process.stdout.write(JSON.stringify({ valid }));
    process.exit(0);
}

main().catch((err) => {
    process.stderr.write(String(err?.stack || err) + "\n");
    process.exit(1);
});
