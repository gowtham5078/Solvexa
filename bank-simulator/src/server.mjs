import crypto from 'node:crypto';
import http from 'node:http';
import path from 'node:path';
import { pathToFileURL } from 'node:url';

const INSTITUTION = process.env.BANK_INSTITUTION || 'Demo Bank';
const KEY_ID = process.env.BANK_KEY_ID || 'bank-key-01';
const PORT = Number(process.env.BANK_SIM_PORT || 8090);

export function createBankKeyPair() {
  const { publicKey, privateKey } = crypto.generateKeyPairSync('ed25519');
  const publicKeyBase64 = publicKey.export({ type: 'spki', format: 'der' }).toString('base64');
  const now = new Date();
  const validFrom = new Date(now.getTime() - 60_000).toISOString();
  const validUntil = new Date(now.getTime() + 365 * 24 * 60 * 60 * 1000).toISOString();
  return { institution: INSTITUTION, keyId: KEY_ID, publicKey, privateKey, publicKeyBase64, validFrom, validUntil };
}

export function buildCanonicalPayload({
  institution,
  snapshotId,
  assetAmountMinor,
  currency,
  available,
  accountScope,
  issuedAt,
  expiresAt,
  keyId,
}) {
  const issuedMs = new Date(issuedAt).getTime();
  const expiresMs = new Date(expiresAt).getTime();
  return [
    String(institution).trim(),
    String(snapshotId).trim(),
    String(assetAmountMinor),
    String(currency).trim().toUpperCase(),
    String(Boolean(available)),
    String(accountScope).trim(),
    String(issuedMs),
    String(expiresMs),
    String(keyId).trim(),
  ].join('|');
}

export function createSignedAttestation(keyBundle, input) {
  const currency = (input.currency || 'INR').trim().toUpperCase();
  const accountScope = (input.accountScope || `POOLED_CUSTOMER_TRUST_${currency}`).trim();
  const available = input.available !== undefined ? Boolean(input.available) : true;
  const nowMs = Date.now();
  const ttlSeconds = Number(input.ttlSeconds || 3600);
  const issuedAt = input.issuedAt || new Date(nowMs).toISOString();
  const expiresAt = input.expiresAt || new Date(nowMs + ttlSeconds * 1000).toISOString();

  const payloadFields = {
    institution: keyBundle.institution,
    snapshotId: input.snapshotId,
    assetAmountMinor: Number(input.assetAmountMinor),
    currency,
    available,
    accountScope,
    issuedAt,
    expiresAt,
    keyId: keyBundle.keyId,
  };

  const canonical = buildCanonicalPayload(payloadFields);
  const signature = crypto.sign(null, Buffer.from(canonical, 'utf8'), keyBundle.privateKey).toString('base64');

  return {
    ...payloadFields,
    signature,
  };
}

export function createSimulatorServer(keyBundle = createBankKeyPair()) {
  return http.createServer(async (req, res) => {
    res.setHeader('Content-Type', 'application/json');
    if (req.method === 'GET' && req.url === '/health') {
      res.writeHead(200);
      res.end(JSON.stringify({ service: 'bank-simulator', status: 'UP', institution: keyBundle.institution, keyId: keyBundle.keyId }));
      return;
    }

    if (req.method === 'GET' && req.url === '/api/bank/keys') {
      res.writeHead(200);
      res.end(JSON.stringify([
        {
          institution: keyBundle.institution,
          keyId: keyBundle.keyId,
          publicKeyBase64: keyBundle.publicKeyBase64,
          validFrom: keyBundle.validFrom,
          validUntil: keyBundle.validUntil,
        },
      ]));
      return;
    }

    if (req.method === 'POST' && req.url === '/api/bank/attestations') {
      try {
        const chunks = [];
        for await (const chunk of req) {
          chunks.push(chunk);
        }
        const body = JSON.parse(Buffer.concat(chunks).toString('utf8') || '{}');
        if (!body.snapshotId || body.assetAmountMinor === undefined) {
          res.writeHead(400);
          res.end(JSON.stringify({ error: 'snapshotId and assetAmountMinor are required' }));
          return;
        }
        const attestation = createSignedAttestation(keyBundle, body);
        res.writeHead(201);
        res.end(JSON.stringify(attestation));
      } catch (err) {
        res.writeHead(400);
        res.end(JSON.stringify({ error: err.message }));
      }
      return;
    }

    res.writeHead(404);
    res.end(JSON.stringify({ error: 'Not found' }));
  });
}

if (process.argv[1] && import.meta.url === pathToFileURL(path.resolve(process.argv[1])).href) {
  const keyBundle = createBankKeyPair();
  const server = createSimulatorServer(keyBundle);
  server.listen(PORT, () => {
    console.log(`VeriLedger Bank Simulator listening on http://localhost:${PORT} (keyId=${keyBundle.keyId})`);
  });
}
