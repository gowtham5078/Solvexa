import { useCallback, useEffect, useState, type FormEvent } from 'react';
import { Link } from 'react-router-dom';
import {
  anchorMerkleRoot,
  assignAuditor,
  buildMerkleTree,
  compromiseTrustedBankKey,
  extractApiErrorMessage,
  fetchAvailableAuditors,
  fetchExternalAnchors,
  fetchMerkleTree,
  fetchProofJobStatus,
  fetchProofsForSnapshot,
  fetchSnapshotAttestations,
  fetchSnapshots,
  fetchTrustedBankKeys,
  generateSnapshot,
  generateZkProof,
  generateZkProofAsync,
  registerTrustedBankKey,
  revokeBankAttestation,
  revokeTrustedBankKey,
  rotateTrustedBankKey,
  submitBankAttestation,
} from '../../api/client';
import { AlertBanner } from '../../components/AlertBanner';
import { LoadingSkeleton } from '../../components/LoadingSkeleton';
import { ConfirmDialog, Modal } from '../../components/Modal';
import { StatusBadge } from '../../components/StatusBadge';
import { useToast } from '../../context/ToastContext';
import type {
  BankAttestationResponse,
  BankTrustedKeyResponse,
  ExternalAnchorResponse,
  MerkleTreeResponse,
  ProofJobStatusResponse,
  ProofRecordResponse,
  SnapshotResponse,
  UserResponse,
} from '../../types/api';
import { formatMinorUnits } from '../../utils/currency';

export function AdminSolvencyPanel() {
  const { showToast } = useToast();
  const [snapshots, setSnapshots] = useState<SnapshotResponse[]>([]);
  const [auditors, setAuditors] = useState<UserResponse[]>([]);
  const [trustedKeys, setTrustedKeys] = useState<BankTrustedKeyResponse[]>([]);
  const [anchors, setAnchors] = useState<ExternalAnchorResponse[]>([]);
  const [selectedSnapshotId, setSelectedSnapshotId] = useState<string>('');
  const [attestations, setAttestations] = useState<BankAttestationResponse[]>([]);
  const [tree, setTree] = useState<MerkleTreeResponse | null>(null);
  const [proofs, setProofs] = useState<ProofRecordResponse[]>([]);
  const [asyncJob, setAsyncJob] = useState<ProofJobStatusResponse | null>(null);
  const [selectedAuditorId, setSelectedAuditorId] = useState('');
  const [loading, setLoading] = useState(true);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const [keyModalOpen, setKeyModalOpen] = useState(false);
  const [institution, setInstitution] = useState('Reserve Custodian Bank');
  const [keyId, setKeyId] = useState('');
  const [publicKeyBase64, setPublicKeyBase64] = useState('');

  const [rotateTargetKeyId, setRotateTargetKeyId] = useState<string | null>(null);
  const [rotateNewKeyId, setRotateNewKeyId] = useState('');
  const [rotatePublicKeyBase64, setRotatePublicKeyBase64] = useState('');
  const [rotateReason, setRotateReason] = useState('');

  const [attestModalOpen, setAttestModalOpen] = useState(false);
  const [attInstitution, setAttInstitution] = useState('Demo Bank');
  const [attAmountMajor, setAttAmountMajor] = useState('');
  const [attKeyId, setAttKeyId] = useState('');
  const [attScope, setAttScope] = useState('POOLED_CUSTOMER_TRUST_INR');
  const [attIssuedAt, setAttIssuedAt] = useState(() => new Date().toISOString());
  const [attExpiresAt, setAttExpiresAt] = useState(() => new Date(Date.now() + 3600_000).toISOString());
  const [attSignature, setAttSignature] = useState('');

  const [revokeTarget, setRevokeTarget] = useState<{
    type: 'KEY' | 'KEY_COMPROMISE' | 'ATTESTATION';
    id: string;
    label: string;
  } | null>(null);

  const loadSnapshotDetail = useCallback(async (snapshotId: string) => {
    if (!snapshotId) return;
    const [attList, treeRes, proofList] = await Promise.all([
      fetchSnapshotAttestations(snapshotId).catch(() => []),
      fetchMerkleTree(snapshotId).catch(() => null),
      fetchProofsForSnapshot(snapshotId).catch(() => []),
    ]);
    setAttestations(attList);
    setTree(treeRes);
    setProofs(proofList);
  }, []);

  const loadAll = useCallback(async () => {
    setLoading(true);
    try {
      const [snapList, audList, keyList, anchorList] = await Promise.all([
        fetchSnapshots('INR'),
        fetchAvailableAuditors().catch(() => []),
        fetchTrustedBankKeys().catch(() => []),
        fetchExternalAnchors().catch(() => []),
      ]);
      setSnapshots(snapList);
      setAuditors(audList);
      setTrustedKeys(keyList);
      setAnchors(anchorList);

      const targetId = selectedSnapshotId || snapList[0]?.id || '';
      if (targetId) {
        setSelectedSnapshotId(targetId);
        await loadSnapshotDetail(targetId);
      }
      if (audList.length > 0 && !selectedAuditorId) {
        setSelectedAuditorId(audList[0].id);
      }
      setError(null);
    } catch (err) {
      setError(extractApiErrorMessage(err, 'Unable to load solvency workspace'));
    } finally {
      setLoading(false);
    }
  }, [selectedSnapshotId, selectedAuditorId, loadSnapshotDetail]);

  useEffect(() => {
    loadAll();
  }, [loadAll]);

  useEffect(() => {
    if (!asyncJob || (asyncJob.status !== 'QUEUED' && asyncJob.status !== 'PROCESSING')) {
      return;
    }
    let cancelled = false;
    const timer = setInterval(async () => {
      if (cancelled) return;
      try {
        const updated = await fetchProofJobStatus(asyncJob.jobId);
        if (cancelled) return;
        setAsyncJob(updated);
        if (updated.status === 'COMPLETED' || updated.status === 'FAILED') {
          clearInterval(timer);
          showToast(
            updated.status === 'COMPLETED'
              ? 'Async ZK solvency proof generated!'
              : `ZK proof job failed: ${updated.message || 'unknown'}`,
            updated.status === 'COMPLETED' ? 'success' : 'danger',
          );
          if (selectedSnapshotId) await loadSnapshotDetail(selectedSnapshotId);
        }
      } catch (err) {
        cancelled = true;
        clearInterval(timer);
        setAsyncJob((prev) =>
          prev
            ? {
                ...prev,
                status: 'FAILED',
                message: extractApiErrorMessage(err, 'Stopped polling proof job status after transport error'),
              }
            : null,
        );
      }
    }, 2500);
    return () => {
      cancelled = true;
      clearInterval(timer);
    };
  }, [asyncJob, selectedSnapshotId, loadSnapshotDetail, showToast]);

  const handleSelectSnapshot = async (snapshotId: string) => {
    setSelectedSnapshotId(snapshotId);
    await loadSnapshotDetail(snapshotId);
  };

  const runAction = async (fn: () => Promise<void>, successMessage: string) => {
    setBusy(true);
    try {
      await fn();
      showToast(successMessage, 'success');
      await loadAll();
    } catch (err) {
      showToast(extractApiErrorMessage(err, 'Operation failed'), 'danger');
    } finally {
      setBusy(false);
    }
  };

  const handleRegisterKey = async (e: FormEvent) => {
    e.preventDefault();
    setBusy(true);
    try {
      const now = new Date();
      const until = new Date(now.getTime() + 365 * 86400 * 1000);
      await registerTrustedBankKey({
        institution: institution.trim(),
        keyId: keyId.trim(),
        publicKeyBase64: publicKeyBase64.trim(),
        validFrom: now.toISOString(),
        validUntil: until.toISOString(),
      });
      showToast(`Registered trusted bank key ${keyId}`, 'success');
      setKeyModalOpen(false);
      setKeyId('');
      setPublicKeyBase64('');
      await loadAll();
    } catch (err) {
      showToast(extractApiErrorMessage(err, 'Failed to register bank key'), 'danger');
    } finally {
      setBusy(false);
    }
  };

  const handleConfirmRevoke = async (reason: string) => {
    if (!revokeTarget) return;
    setBusy(true);
    try {
      if (revokeTarget.type === 'KEY') {
        await revokeTrustedBankKey(revokeTarget.id, reason);
        showToast(`Revoked key ${revokeTarget.id} and suspended its attestations`, 'warn');
      } else if (revokeTarget.type === 'KEY_COMPROMISE') {
        await compromiseTrustedBankKey(revokeTarget.id, reason);
        showToast(`Marked key ${revokeTarget.id} COMPROMISED & invalidated proofs`, 'warn');
      } else {
        await revokeBankAttestation(revokeTarget.id, reason);
        showToast('Revoked bank attestation', 'warn');
      }
      setRevokeTarget(null);
      await loadAll();
    } catch (err) {
      showToast(extractApiErrorMessage(err, 'Revocation failed'), 'danger');
    } finally {
      setBusy(false);
    }
  };

  const handleRotateKey = async (e: FormEvent) => {
    e.preventDefault();
    if (!rotateTargetKeyId) return;
    setBusy(true);
    try {
      const now = new Date();
      const until = new Date(now.getTime() + 365 * 86400 * 1000);
      await rotateTrustedBankKey(rotateTargetKeyId, {
        newKeyId: rotateNewKeyId.trim(),
        publicKeyBase64: rotatePublicKeyBase64.trim(),
        validFrom: now.toISOString(),
        validUntil: until.toISOString(),
        reason: rotateReason.trim() || undefined,
      });
      showToast(`Rotated key ${rotateTargetKeyId} to ${rotateNewKeyId.trim()}`, 'success');
      setRotateTargetKeyId(null);
      setRotateNewKeyId('');
      setRotatePublicKeyBase64('');
      setRotateReason('');
      await loadAll();
    } catch (err) {
      showToast(extractApiErrorMessage(err, 'Key rotation failed'), 'danger');
    } finally {
      setBusy(false);
    }
  };

  const handleSubmitAttestation = async (e: FormEvent) => {
    e.preventDefault();
    if (!activeSnapshot) return;
    const major = Number(attAmountMajor);
    if (!Number.isFinite(major) || major < 0) {
      showToast('Enter a valid non-negative reserve amount in INR', 'danger');
      return;
    }
    setBusy(true);
    try {
      await submitBankAttestation({
        institution: attInstitution.trim(),
        snapshotId: activeSnapshot.id,
        assetAmountMinor: Math.round(major * 100),
        currency: activeSnapshot.currency,
        available: true,
        accountScope: attScope.trim(),
        issuedAt: attIssuedAt.trim(),
        expiresAt: attExpiresAt.trim(),
        keyId: attKeyId.trim(),
        signature: attSignature.trim(),
      });
      showToast('Verified and accepted Ed25519 bank asset attestation', 'success');
      setAttestModalOpen(false);
      setAttSignature('');
      await loadAll();
    } catch (err) {
      showToast(extractApiErrorMessage(err, 'Attestation verification failed'), 'danger');
    } finally {
      setBusy(false);
    }
  };

  if (loading && snapshots.length === 0) {
    return <LoadingSkeleton rows={5} />;
  }

  const activeSnapshot = snapshots.find((s) => s.id === selectedSnapshotId) ?? null;

  return (
    <div className="page-stack">
      {error && <AlertBanner tone="danger">{error}</AlertBanner>}

      <section className="card">
        <div className="kpi-top" style={{ marginBottom: '0.85rem' }}>
          <div>
            <h2>Financial Snapshots & Proof Pipeline</h2>
            <p className="subtitle">
              Manage liabilities snapshots, auditor assignments, Merkle Sum Trees, external anchors, and ZK proofs.
            </p>
          </div>
          <button
            type="button"
            className="btn-primary"
            disabled={busy}
            onClick={() =>
              runAction(
                async () => {
                  const s = await generateSnapshot('INR', 'Admin solvency cycle');
                  setSelectedSnapshotId(s.id);
                },
                'Generated new financial snapshot',
              )
            }
          >
            + Generate Snapshot
          </button>
        </div>

        <div className="table-wrap">
          <table className="data-table">
            <thead>
              <tr>
                <th>Snapshot ID</th>
                <th className="num">Total Liabilities</th>
                <th>Accounts</th>
                <th>Snapshot Status</th>
                <th>Review Stage</th>
                <th>Action</th>
              </tr>
            </thead>
            <tbody>
              {snapshots.map((snap) => (
                <tr
                  key={snap.id}
                  className="clickable"
                  style={snap.id === selectedSnapshotId ? { background: '#eff6ff' } : undefined}
                  onClick={() => handleSelectSnapshot(snap.id)}
                >
                  <td className="mono">{snap.id.slice(0, 12)}...</td>
                  <td className="num">{formatMinorUnits(snap.totalLiabilitiesMinor, snap.currency)}</td>
                  <td>{snap.accountCount}</td>
                  <td>
                    <StatusBadge status={snap.status} />
                  </td>
                  <td>
                    <StatusBadge status={snap.reviewStatus} />
                  </td>
                  <td>
                    <Link to={`/snapshots/${snap.id}`} className="button-secondary btn-sm">
                      Details
                    </Link>
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </section>

      {activeSnapshot && (
        <section className="card">
          <div className="kpi-top" style={{ marginBottom: '0.75rem' }}>
            <div>
              <h2>Selected Snapshot Workflow — {activeSnapshot.id.slice(0, 8)}...</h2>
              <p className="subtitle">
                Liabilities: {formatMinorUnits(activeSnapshot.totalLiabilitiesMinor, activeSnapshot.currency)} · Watermark #{activeSnapshot.ledgerWatermark}
              </p>
            </div>
            <StatusBadge status={activeSnapshot.reviewStatus} />
          </div>

          <div className="form-grid" style={{ marginBottom: '0.9rem' }}>
            <label className="field">
              <span>Assign Independent Auditor</span>
              <div className="action-row">
                <select value={selectedAuditorId} onChange={(e) => setSelectedAuditorId(e.target.value)}>
                  {auditors.map((aud) => (
                    <option key={aud.id} value={aud.id}>
                      {aud.name} ({aud.email})
                    </option>
                  ))}
                </select>
                <button
                  type="button"
                  className="btn-secondary"
                  disabled={busy || !selectedAuditorId}
                  onClick={() =>
                    runAction(
                      async () => {
                        await assignAuditor(activeSnapshot.id, selectedAuditorId);
                      },
                      'Auditor assigned to snapshot',
                    )
                  }
                >
                  Assign
                </button>
              </div>
            </label>
          </div>

          <div className="action-row">
            <button
              type="button"
              className="btn-secondary"
              disabled={busy}
              onClick={() =>
                runAction(
                  async () => {
                    await buildMerkleTree(activeSnapshot.id);
                  },
                  'Built Poseidon Merkle Sum Tree',
                )
              }
            >
              Build Merkle Tree
            </button>
            <button
              type="button"
              className="btn-secondary"
              disabled={busy || !tree}
              onClick={() =>
                runAction(
                  async () => {
                    if (tree) await anchorMerkleRoot(activeSnapshot.id, tree.rootHash);
                  },
                  'Anchored Merkle root externally',
                )
              }
            >
              Anchor Merkle Root
            </button>
            <button
              type="button"
              className="btn-secondary"
              disabled={busy}
              onClick={() => {
                setAttKeyId(trustedKeys.find((k) => !k.revoked && k.status !== 'SUPERSEDED')?.keyId ?? '');
                setAttestModalOpen(true);
              }}
            >
              + Submit Bank Attestation
            </button>
            <button
              type="button"
              className="btn-primary"
              disabled={busy}
              onClick={() =>
                runAction(
                  async () => {
                    await generateZkProof(activeSnapshot.id);
                  },
                  'Generated Groth16 ZK proof synchronously',
                )
              }
            >
              Generate ZK Proof (Sync)
            </button>
            <button
              type="button"
              className="btn-secondary"
              disabled={busy}
              onClick={async () => {
                setBusy(true);
                try {
                  const job = await generateZkProofAsync(activeSnapshot.id);
                  setAsyncJob(job);
                  showToast(`Queued async ZK job ${job.jobId.slice(0, 8)}...`, 'info');
                } catch (err) {
                  showToast(extractApiErrorMessage(err, 'Failed to queue async proof'), 'danger');
                } finally {
                  setBusy(false);
                }
              }}
            >
              Queue Async ZK Job
            </button>
          </div>

          {asyncJob && (
            <div className="status-panel">
              <div className="kpi-top">
                <strong>Async ZK Prover Job ({asyncJob.jobId.slice(0, 12)}...)</strong>
                <StatusBadge status={asyncJob.status} />
              </div>
              <p className="helper-text">{asyncJob.message}</p>
              {asyncJob.proofId && (
                <p className="helper-text mono">Generated Proof ID: {asyncJob.proofId}</p>
              )}
            </div>
          )}

          <div className="grid-2" style={{ marginTop: '1rem' }}>
            <div className="status-panel" style={{ marginTop: 0 }}>
              <h3>Snapshot Bank Attestations ({attestations.length})</h3>
              {attestations.length === 0 ? (
                <p className="helper-text">No bank attestations attached yet.</p>
              ) : (
                attestations.map((att) => (
                  <div
                    key={att.id}
                    className="kpi-top"
                    style={{ padding: '0.45rem 0', borderBottom: '1px solid #e2e8f0' }}
                  >
                    <div>
                      <strong>{att.institution}</strong>
                      <div className="num">{formatMinorUnits(att.assetAmountMinor, att.currency)}</div>
                    </div>
                    <div className="action-row">
                      <StatusBadge status={att.status} />
                      {att.status === 'ACCEPTED' && (
                        <button
                          type="button"
                          className="btn-danger btn-sm"
                          onClick={() =>
                            setRevokeTarget({
                              type: 'ATTESTATION',
                              id: att.id,
                              label: att.institution,
                            })
                          }
                        >
                          Revoke
                        </button>
                      )}
                    </div>
                  </div>
                ))
              )}
            </div>

            <div className="status-panel" style={{ marginTop: 0 }}>
              <h3>Snapshot ZK Proofs ({proofs.length})</h3>
              {proofs.length === 0 ? (
                <p className="helper-text">No proofs generated for this snapshot yet.</p>
              ) : (
                proofs.map((p) => (
                  <div
                    key={p.id}
                    className="kpi-top"
                    style={{ padding: '0.45rem 0', borderBottom: '1px solid #e2e8f0' }}
                  >
                    <div>
                      <span className="mono">{p.id.slice(0, 12)}...</span>
                      <div className="helper-text" style={{ marginTop: 0 }}>
                        Assets {formatMinorUnits(p.attestedAssetsMinor, 'INR')}
                      </div>
                    </div>
                    <StatusBadge status={p.status} />
                  </div>
                ))
              )}
            </div>
          </div>
        </section>
      )}

      <section className="card">
        <div className="kpi-top" style={{ marginBottom: '0.85rem' }}>
          <div>
            <h2>Trusted Ed25519 Bank Keys & External Anchors</h2>
            <p className="subtitle">
              Revoking a compromised bank key immediately invalidates its accepted attestations from proof verification.
            </p>
          </div>
          <button type="button" className="btn-primary" onClick={() => setKeyModalOpen(true)}>
            + Register Trusted Bank Key
          </button>
        </div>

        <div className="grid-2">
          <div>
            <h3>Trusted Bank Keys ({trustedKeys.length})</h3>
            <table className="data-table">
              <thead>
                <tr>
                  <th>Key ID</th>
                  <th>Institution</th>
                  <th>Status</th>
                  <th>Action</th>
                </tr>
              </thead>
              <tbody>
                {trustedKeys.map((k) => (
                  <tr key={k.id}>
                    <td className="mono">{k.keyId}</td>
                    <td>{k.institution}</td>
                    <td>
                      <StatusBadge status={k.status ?? (k.revoked ? 'REVOKED' : 'ACTIVE')} />
                    </td>
                    <td>
                      {!k.revoked && k.status !== 'SUPERSEDED' && (
                        <div className="action-row">
                          <button
                            type="button"
                            className="btn-secondary btn-sm"
                            onClick={() => setRotateTargetKeyId(k.keyId)}
                          >
                            Rotate
                          </button>
                          <button
                            type="button"
                            className="btn-danger btn-sm"
                            onClick={() => setRevokeTarget({ type: 'KEY', id: k.keyId, label: k.keyId })}
                          >
                            Revoke
                          </button>
                          <button
                            type="button"
                            className="btn-danger btn-sm"
                            onClick={() =>
                              setRevokeTarget({ type: 'KEY_COMPROMISE', id: k.keyId, label: `${k.keyId} (COMPROMISED)` })
                            }
                          >
                            Compromise
                          </button>
                        </div>
                      )}
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>

          <div>
            <h3>External Merkle Anchors ({anchors.length})</h3>
            <table className="data-table">
              <thead>
                <tr>
                  <th>Snapshot</th>
                  <th>Type</th>
                  <th>Anchored At</th>
                </tr>
              </thead>
              <tbody>
                {anchors.map((a) => (
                  <tr key={a.id}>
                    <td className="mono">{a.snapshotId.slice(0, 10)}...</td>
                    <td>
                      <StatusBadge status="ANCHORED" label={a.anchorType} />
                    </td>
                    <td>{new Date(a.anchoredAt).toLocaleString()}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        </div>
      </section>

      <Modal open={keyModalOpen} title="Register Trusted Ed25519 Bank Key" onClose={() => setKeyModalOpen(false)}>
        <form className="form-stack" onSubmit={handleRegisterKey}>
          <label className="field">
            <span>Custodian Bank Institution</span>
            <input type="text" value={institution} onChange={(e) => setInstitution(e.target.value)} required />
          </label>
          <label className="field">
            <span>Key ID</span>
            <input
              type="text"
              className="mono"
              value={keyId}
              onChange={(e) => setKeyId(e.target.value)}
              placeholder="e.g. bank-key-02"
              required
            />
          </label>
          <label className="field">
            <span>Ed25519 Public Key (Base64 X.509/SPKI)</span>
            <textarea
              className="mono"
              value={publicKeyBase64}
              onChange={(e) => setPublicKeyBase64(e.target.value)}
              required
              placeholder="MCowBQYDK2VwAyEA..."
            />
          </label>
          <button type="submit" className="btn-primary" disabled={busy}>
            Register Public Key
          </button>
        </form>
      </Modal>

      <Modal
        open={Boolean(rotateTargetKeyId)}
        title={`Rotate Trusted Bank Key — ${rotateTargetKeyId ?? ''}`}
        onClose={() => setRotateTargetKeyId(null)}
      >
        <form className="form-stack" onSubmit={handleRotateKey}>
          <label className="field">
            <span>Replacement Key ID</span>
            <input
              type="text"
              className="mono"
              value={rotateNewKeyId}
              onChange={(e) => setRotateNewKeyId(e.target.value)}
              placeholder="e.g. bank-key-03"
              required
            />
          </label>
          <label className="field">
            <span>Replacement Ed25519 Public Key (Base64 X.509/SPKI)</span>
            <textarea
              className="mono"
              value={rotatePublicKeyBase64}
              onChange={(e) => setRotatePublicKeyBase64(e.target.value)}
              required
            />
          </label>
          <label className="field">
            <span>Rotation Reason</span>
            <input
              type="text"
              value={rotateReason}
              onChange={(e) => setRotateReason(e.target.value)}
              placeholder="Scheduled quarterly HSM rotation"
            />
          </label>
          <button type="submit" className="btn-primary" disabled={busy}>
            Rotate Key
          </button>
        </form>
      </Modal>

      <Modal
        open={attestModalOpen}
        title="Submit Signed Ed25519 Bank Asset Attestation"
        onClose={() => setAttestModalOpen(false)}
      >
        <form className="form-stack" onSubmit={handleSubmitAttestation}>
          <div className="form-grid">
            <label className="field">
              <span>Issuing Bank Institution</span>
              <input type="text" value={attInstitution} onChange={(e) => setAttInstitution(e.target.value)} required />
            </label>
            <label className="field">
              <span>Trusted Key ID</span>
              <input type="text" className="mono" value={attKeyId} onChange={(e) => setAttKeyId(e.target.value)} required />
            </label>
          </div>
          <div className="form-grid">
            <label className="field">
              <span>Attested Reserves (INR)</span>
              <input
                type="number"
                step="0.01"
                value={attAmountMajor}
                onChange={(e) => setAttAmountMajor(e.target.value)}
                required
              />
            </label>
            <label className="field">
              <span>Account Scope</span>
              <input type="text" className="mono" value={attScope} onChange={(e) => setAttScope(e.target.value)} required />
            </label>
          </div>
          <div className="form-grid">
            <label className="field">
              <span>Issued At (ISO-8601 UTC)</span>
              <input type="text" className="mono" value={attIssuedAt} onChange={(e) => setAttIssuedAt(e.target.value)} required />
            </label>
            <label className="field">
              <span>Expires At (ISO-8601 UTC)</span>
              <input type="text" className="mono" value={attExpiresAt} onChange={(e) => setAttExpiresAt(e.target.value)} required />
            </label>
          </div>
          <label className="field">
            <span>Ed25519 Signature (Base64)</span>
            <textarea
              className="mono"
              value={attSignature}
              onChange={(e) => setAttSignature(e.target.value)}
              required
            />
          </label>
          <button type="submit" className="btn-primary" disabled={busy}>
            Verify &amp; Submit Attestation
          </button>
        </form>
      </Modal>

      <ConfirmDialog
        open={Boolean(revokeTarget)}
        title={
          revokeTarget?.type === 'KEY_COMPROMISE'
            ? 'Mark Trusted Key Compromised'
            : `Revoke ${revokeTarget?.type === 'KEY' ? 'Trusted Bank Key' : 'Bank Attestation'}`
        }
        message={`This cryptographic action on ${revokeTarget?.label} is permanent and recorded in the immutable audit log.`}
        confirmLabel="Confirm Action"
        danger
        requireReason
        busy={busy}
        onCancel={() => setRevokeTarget(null)}
        onConfirm={handleConfirmRevoke}
      />
    </div>
  );
}
