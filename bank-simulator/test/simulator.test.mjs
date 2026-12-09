import test from 'node:test';
import assert from 'node:assert/strict';
import crypto from 'node:crypto';
import {
  buildCanonicalPayload,
  createBankKeyPair,
  createSignedAttestation,
} from '../src/server.mjs';

test('bank simulator generates valid Ed25519 SPKI key and verifiable attestation', () => {
  const bundle = createBankKeyPair();
  const attestation = createSignedAttestation(bundle, {
    snapshotId: '11111111-1111-1111-1111-111111111111',
    assetAmountMinor: 600000,
    currency: 'INR',
  });

  const canonical = buildCanonicalPayload(attestation);
  const verified = crypto.verify(
    null,
    Buffer.from(canonical, 'utf8'),
    bundle.publicKey,
    Buffer.from(attestation.signature, 'base64'),
  );

  assert.equal(verified, true);
  assert.equal(attestation.accountScope, 'POOLED_CUSTOMER_TRUST_INR');
});
