import { useCallback, useEffect, useState, type FormEvent } from 'react';
import { useSearchParams } from 'react-router-dom';
import {
  extractApiErrorMessage,
  fetchCircuitVersions,
  fetchProofById,
  fetchProofVerifications,
  fetchPublishedProofs,
  verifyStoredProof,
  verifySubmittedProof,
} from '../api/client';
import { AlertBanner } from '../components/AlertBanner';
import { LoadingSkeleton } from '../components/LoadingSkeleton';
import { StatusBadge } from '../components/StatusBadge';
import { useOptionalAuth } from '../context/AuthContext';
import type {
  CircuitVersionResponse,
  ProofRecordResponse,
  ProofVerificationResponse,
  VerificationOutcome,
} from '../types/api';
import { formatMinorUnits } from '../utils/currency';

const OUTCOME_DESCRIPTIONS: Record<VerificationOutcome, string> = {
  VERIFIED_SOLVENT:
    'Verified – Solvent: Groth16 proof is cryptographically valid and attested bank assets cover all committed liabilities.',
  VERIFIED_NOT_SOLVENT:
    'Verified – Not solvent: Proof is cryptographically valid, but attested assets are less than committed liabilities.',
  INVALID_PROOF:
    'Invalid proof: Cryptographic Groth16 verification failed, public inputs were altered, or an unknown/mismatched verification key version was supplied.',
  MISSING_ATTESTATION:
    'Missing attestation: Authenticated active bank asset evidence is missing, expired, revoked, or does not match the proof binding.',
  STALE_SNAPSHOT:
    'Stale snapshot: Committed financial snapshot was superseded by a newer approved snapshot or external anchor validation failed.',
};

export function ProofVerificationPage() {
  const auth = useOptionalAuth();
  const canViewVerificationHistory =
    auth?.user?.role === 'ADMIN' || auth?.user?.role === 'AUDITOR';
  const [searchParams] = useSearchParams();
  const initialProofId = searchParams.get('proofId') ?? '';

  const [publishedProofs, setPublishedProofs] = useState<ProofRecordResponse[]>([]);
  const [circuits, setCircuits] = useState<CircuitVersionResponse[]>([]);
  const [selectedProofId, setSelectedProofId] = useState(initialProofId);
  const [selectedProof, setSelectedProof] = useState<ProofRecordResponse | null>(null);
  const [history, setHistory] = useState<ProofVerificationResponse[]>([]);

  const [subSnapshotId, setSubSnapshotId] = useState('');
  const [subCircuitVersion, setSubCircuitVersion] = useState('SOLVENCY_MST_D4_V1');
  const [subVkeyVersion, setSubVkeyVersion] = useState('GROTH16_BN254_VK_V1');
  const [subProofJson, setSubProofJson] = useState('');
  const [subPublicSignalsJson, setSubPublicSignalsJson] = useState('[]');

  const [verificationResult, setVerificationResult] = useState<ProofVerificationResponse | null>(null);
  const [loading, setLoading] = useState(true);
  const [verifying, setVerifying] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const hydrateSubmissionFromProof = useCallback((p: ProofRecordResponse) => {
    setSelectedProof(p);
    setSubSnapshotId(p.snapshotId);
    setSubCircuitVersion(p.circuitVersion);
    setSubVkeyVersion(p.vkeyVersion);
    setSubProofJson(p.proofJson);
    setSubPublicSignalsJson(p.publicInputsJson);
  }, []);

  const loadHistory = useCallback(
    async (proofId: string) => {
      if (!proofId || !canViewVerificationHistory) {
        setHistory([]);
        return;
      }
      const list = await fetchProofVerifications(proofId).catch(() => []);
      setHistory(list);
    },
    [canViewVerificationHistory],
  );

  const loadInitial = useCallback(async () => {
    setLoading(true);
    try {
      const [proofs, circuitList] = await Promise.all([
        fetchPublishedProofs(),
        fetchCircuitVersions(),
      ]);
      setPublishedProofs(proofs);
      setCircuits(circuitList);

      if (initialProofId) {
        const fetched = await fetchProofById(initialProofId).catch(() => null);
        if (fetched) {
          setSelectedProofId(fetched.id);
          hydrateSubmissionFromProof(fetched);
          await loadHistory(fetched.id);
        }
      } else if (proofs.length > 0) {
        setSelectedProofId(proofs[0].id);
        hydrateSubmissionFromProof(proofs[0]);
        await loadHistory(proofs[0].id);
      }
      setError(null);
    } catch (err) {
      setError(extractApiErrorMessage(err, 'Unable to load verification registry'));
    } finally {
      setLoading(false);
    }
  }, [initialProofId, hydrateSubmissionFromProof, loadHistory]);

  useEffect(() => {
    loadInitial();
  }, [loadInitial]);

  const handleSelectProof = (proofId: string) => {
    setSelectedProofId(proofId);
    setVerificationResult(null);
    const match = publishedProofs.find((p) => p.id === proofId);
    if (match) {
      hydrateSubmissionFromProof(match);
      void loadHistory(match.id);
    }
  };

  const handleVerifyStored = async () => {
    if (!selectedProofId) return;
    setVerifying(true);
    setError(null);
    try {
      const res = await verifyStoredProof(selectedProofId);
      setVerificationResult(res);
      await loadHistory(selectedProofId);
    } catch (err) {
      setError(extractApiErrorMessage(err, 'Unable to verify stored proof'));
    } finally {
      setVerifying(false);
    }
  };

  const handleVerifyIndependent = async (e: FormEvent) => {
    e.preventDefault();
    setVerifying(true);
    setError(null);
    try {
      const parsedSignals = JSON.parse(subPublicSignalsJson) as string[];
      if (!Array.isArray(parsedSignals)) {
        throw new Error('Public signals must be a JSON array of decimal field strings');
      }
      const res = await verifySubmittedProof({
        snapshotId: subSnapshotId.trim(),
        circuitVersion: subCircuitVersion.trim(),
        vkeyVersion: subVkeyVersion.trim(),
        proofJson: subProofJson.trim(),
        publicSignals: parsedSignals.map(String),
      });
      setVerificationResult(res);
      if (selectedProofId) await loadHistory(selectedProofId);
    } catch (err) {
      setError(
        err instanceof SyntaxError
          ? 'Public signals must be valid JSON (array of strings)'
          : extractApiErrorMessage(err, 'Independent proof verification request failed'),
      );
    } finally {
      setVerifying(false);
    }
  };

  const requiresSignIn = auth !== null && !auth.user;

  return (
    <div className="page-stack">
      <section className="page-header">
        <div>
          <h1>Zero-Knowledge Solvency Proof Verifier</h1>
          <p className="subtitle">
            Verify Groth16 BN254 proofs against registered verification keys, committed Merkle liability roots,
            and active Ed25519 bank attestations without revealing customer balances.
          </p>
        </div>
      </section>

      {requiresSignIn && (
        <AlertBanner tone="warn" title="Authentication Required for Live Verification">
          Signed-in Customer, Auditor, or Admin credentials are required to invoke cryptographic verification APIs.
        </AlertBanner>
      )}

      <section className="card">
        {loading && <LoadingSkeleton rows={3} />}
        {error && <AlertBanner tone="danger">{error}</AlertBanner>}

        {!loading && publishedProofs.length > 0 && (
          <div className="form-stack">
            <div className="action-row" style={{ alignItems: 'flex-end' }}>
              <label className="field" style={{ flex: 1, minWidth: 260 }}>
                <span>Published Solvency Proof</span>
                <select value={selectedProofId} onChange={(e) => handleSelectProof(e.target.value)}>
                  {publishedProofs.map((p) => (
                    <option key={p.id} value={p.id}>
                      {p.id.slice(0, 8)}… — Snapshot {p.snapshotId.slice(0, 8)}… ({p.status}, {p.circuitVersion})
                    </option>
                  ))}
                </select>
              </label>
              <button
                type="button"
                className="btn-primary"
                onClick={handleVerifyStored}
                disabled={verifying || !selectedProofId || requiresSignIn}
              >
                {verifying ? 'Verifying...' : 'Verify Stored Proof'}
              </button>
            </div>

            {selectedProof && (
              <dl className="status-grid" style={{ marginTop: '0.5rem' }}>
                <dt>Stored Outcome</dt>
                <dd>
                  <StatusBadge status={selectedProof.status} />
                </dd>
                <dt>Verified Bank Assets</dt>
                <dd className="num">{formatMinorUnits(selectedProof.attestedAssetsMinor, 'INR')}</dd>
                <dt>Committed Liabilities</dt>
                <dd className="num">{formatMinorUnits(selectedProof.totalLiabilitiesMinor, 'INR')}</dd>
                <dt>Merkle Root</dt>
                <dd className="mono">{selectedProof.merkleRoot}</dd>
              </dl>
            )}
          </div>
        )}

        {verificationResult && (
          <div className="status-panel">
            <div className="kpi-top" style={{ marginBottom: '0.5rem' }}>
              <strong>Live Cryptographic Verification Result</strong>
              <StatusBadge status={verificationResult.outcome} />
            </div>
            <p className="subtitle" style={{ marginBottom: '0.65rem' }}>
              {OUTCOME_DESCRIPTIONS[verificationResult.outcome]}
            </p>
            <dl className="status-grid">
              <dt>Groth16 Pairings</dt>
              <dd>
                <StatusBadge status={verificationResult.cryptographicallyValid ? 'VALID' : 'INVALID_PROOF'} />
              </dd>
              <dt>Solvency Asserted</dt>
              <dd>
                <StatusBadge
                  status={verificationResult.solvent ? 'VERIFIED_SOLVENT' : 'VERIFIED_NOT_SOLVENT'}
                />
              </dd>
              <dt>Verification Message</dt>
              <dd>{verificationResult.details}</dd>
            </dl>
          </div>
        )}
      </section>

      <section className="card">
        <div className="kpi-top" style={{ marginBottom: '0.75rem' }}>
          <div>
            <h2>Independent Proof Submission</h2>
            <p className="subtitle">
              Submit Groth16 proof JSON &amp; public signals directly to `/api/v1/proofs/verify-independent`.
            </p>
          </div>
        </div>

        <form className="form-stack" onSubmit={handleVerifyIndependent}>
          <div className="form-grid">
            <label className="field">
              <span>Snapshot ID</span>
              <input
                type="text"
                className="mono"
                value={subSnapshotId}
                onChange={(e) => setSubSnapshotId(e.target.value)}
                required
              />
            </label>
            <label className="field">
              <span>Circuit Version</span>
              <input
                type="text"
                className="mono"
                value={subCircuitVersion}
                onChange={(e) => setSubCircuitVersion(e.target.value)}
                required
              />
            </label>
            <label className="field">
              <span>Verification Key Version</span>
              <input
                type="text"
                className="mono"
                value={subVkeyVersion}
                onChange={(e) => setSubVkeyVersion(e.target.value)}
                required
              />
            </label>
          </div>

          <label className="field">
            <span>Public Signals JSON</span>
            <textarea
              className="mono"
              value={subPublicSignalsJson}
              onChange={(e) => setSubPublicSignalsJson(e.target.value)}
              required
            />
          </label>

          <label className="field">
            <span>Groth16 Proof JSON</span>
            <textarea
              className="mono"
              value={subProofJson}
              onChange={(e) => setSubProofJson(e.target.value)}
              required
            />
          </label>

          <button type="submit" className="btn-primary" disabled={verifying}>
            {verifying ? 'Verifying Submitted Proof...' : 'Verify Submitted Proof'}
          </button>
        </form>
      </section>

      <div className="grid-2">
        {canViewVerificationHistory && (
          <section className="card">
            <h2>Verification History ({history.length})</h2>
            {history.length === 0 ? (
              <p className="helper-text">No historical verification runs logged for this proof yet.</p>
            ) : (
              <table className="data-table">
                <thead>
                  <tr>
                    <th>Verified At</th>
                    <th>Outcome</th>
                    <th>Details</th>
                  </tr>
                </thead>
                <tbody>
                  {history.map((h) => (
                    <tr key={h.verificationId}>
                      <td>{new Date(h.verifiedAt).toLocaleString()}</td>
                      <td>
                        <StatusBadge status={h.outcome} />
                      </td>
                      <td>{h.details}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            )}
          </section>
        )}

        <section className="card">
          <h2>Registered Circuit Registry ({circuits.length})</h2>
          <table className="data-table">
            <thead>
              <tr>
                <th>Circuit</th>
                <th>Verification Key</th>
                <th>Depth</th>
                <th>Status</th>
              </tr>
            </thead>
            <tbody>
              {circuits.map((c) => (
                <tr key={c.id}>
                  <td className="mono">{c.circuitVersion}</td>
                  <td className="mono">{c.vkeyVersion}</td>
                  <td>{c.treeDepth}</td>
                  <td>
                    <StatusBadge status={c.active ? 'ACTIVE' : 'DISABLED'} />
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </section>
      </div>
    </div>
  );
}
