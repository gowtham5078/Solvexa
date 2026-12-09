import fs from "node:fs";
import path from "node:path";
import { fileURLToPath } from "node:url";
import * as snarkjs from "snarkjs";

const __filename = fileURLToPath(import.meta.url);
const __dirname = path.dirname(__filename);
const BUILD_DIR = path.resolve(__dirname, "..", "build");
const WASM_PATH = path.join(BUILD_DIR, "solvency_js", "solvency.wasm");
const ZKEY_PATH = path.join(BUILD_DIR, "solvency_final.zkey");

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
    if (!fs.existsSync(WASM_PATH) || !fs.existsSync(ZKEY_PATH)) {
        throw new Error("ZK build artifacts missing. Run 'node scripts/compile.mjs' first.");
    }
    const witnessInput = await readInput(process.argv[2]);
    const started = Date.now();
    const { proof, publicSignals } = await snarkjs.groth16.fullProve(
        witnessInput,
        WASM_PATH,
        ZKEY_PATH
    );
    const generationTimeMs = Date.now() - started;
    process.stdout.write(JSON.stringify({ proof, publicSignals, generationTimeMs }));
    process.exit(0);
}

main().catch((err) => {
    process.stderr.write(String(err?.stack || err) + "\n");
    process.exit(1);
});
