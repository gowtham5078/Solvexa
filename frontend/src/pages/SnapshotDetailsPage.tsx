import { useCallback, useEffect, useState, type FormEvent } from 'react';
import { Link, useParams } from 'react-router-dom';
import {
  anchorMerkleRoot,
  assignAuditor,
  attachSnapshotEvidence,
  buildMerkleTree,
  compareMerkleWithAnchor,
  extractApiErrorMessage,
  fetchAvailableAuditors,
  fetchMerkleTree,
  fetchProofsForSnapshot,
  fetchSnapshotAttestations,
  fetchSnapshotById,
  fetchSnapshotCompleteness,
  fetchSnapshotEvidence,
  generateZkProof,
  promoteSnapshotEligibleForProof,
  revokeBankAttestation,
  submitAuditorReview,
  verifyMerkleAnchor,
} from '../api/client';
import { AlertBanner } from '../components/AlertBanner';
import { BalanceCard } from '../components/BalanceCard';
import { LoadingSkeleton } from '../components/LoadingSkeleton';
import { MerkleTreeExplorer } from '../components/MerkleTreeExplorer';
import { StatusBadge } from '../components/StatusBadge';
import { DualComparisonChart } from '../components/SvgCharts';
import { useAuth } from '../context/AuthContext';
import { useToast } from '../context/ToastContext';
import type {
  AnchorComparisonResponse,
  AnchorVerificationResponse,
  AuditEvidenceResponse,
  BankAttestationResponse,
  EvidenceType,
  MerkleTreeResponse,
  PopulationCompletenessReport,
  ProofRecordResponse,
  ReviewDecision,
  SnapshotResponse,
  UserResponse,
} from '../types/api';
import { formatMinorUnits } from '../utils/currency';

const EVIDENCE_TYPES: EvidenceType[] = [
  'BANK_STATEMENTS',
  'RECONCILIATION_REPORT',
  'ACCOUNT_REGISTRY_COUNT',
  'LEDGER_TRIAL_BALANCE',
  'WATERMARK_CUTOFF_PROOF',
  'EXTERNAL_ATTESTATION_REF',
];

export function SnapshotDetailsPage() {
  const { snapshotId } = useParams<{ snapshotId: string }>();
  const { user } = useAuth();
  const { showToast } = useToast();

  const [snapshot, setSnapshot] = useState<SnapshotResponse | null>(null);
  const [completeness, setCompleteness] = useState<PopulationCompletenessReport | null>(null);
  const [evidenceList, setEvidenceList] = useState<AuditEvidenceResponse[]>([]);
  const [auditors, setAuditors] = useState<UserResponse[]>([]);
  const [selectedAuditorId, setSelectedAuditorId] = useState('');
  const [tree, setTree] = useState<MerkleTreeResponse | null>(null);
  const [anchorVerify, setAnchorVerify] = useState<AnchorVerificationResponse | null>(null);
  const [anchorCompare, setAnchorCompare] = useState<AnchorComparisonResponse | null>(null);
  const [attestations, setAttestations] = useState<BankAttestationResponse[]>([]);
  const [proofs, setProofs] = useState<ProofRecordResponse[]>([]);

  const [evidenceType, setEvidenceType] = useState<EvidenceType>('BANK_STATEMENTS');
  const [evidenceRef, setEvidenceRef] = useState('');
  const [evidenceDigest, setEvidenceDigest] = useState('');
  const [reviewDecision, setReviewDecision] = useState<ReviewDecision>('APPROVED');
  const [reviewFindings, setReviewFindings] = useState('');

  const [loading, setLoading] = useState(true);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const loadSnapshot = useCallback(async () => {
    if (!snapshotId) return;
    setLoading(true);
    try {
      const [snap, comp, attList, proofList] = await Promise.all([
        fetchSnapshotById(snapshotId),
        fetchSnapshotCompleteness(snapshotId).catch(() => null),
        fetchSnapshotAttestations(snapshotId).catch(() => []),
        fetchProofsForSnapshot(snapshotId).catch(() => []),
      ]);
      setSnapshot(snap);
      setCompleteness(comp);
      setAttestations(attList);
      setProofs(proofList);

      const ev = await fetchSnapshotEvidence(snapshotId).catch(() => []);
      setEvidenceList(ev);

      if (user?.role === 'ADMIN') {
        const audList = await fetchAvailableAuditors().catch(() => []);
        setAuditors(audList);
        if (audList.length > 0 && !selectedAuditorId) {
          setSelectedAuditorId(audList[0].id);
        }
      }

      const merkle = await fetchMerkleTree(snapshotId).catch(() => null);
      setTree(merkle);
      if (merkle) {
        const av = await verifyMerkleAnchor(snapshotId, merkle.rootHash).catch(() => null);
        setAnchorVerify(av);
      } else {
        setAnchorVerify(null);
      }
      setError(null);
    } catch (err) {
      setError(extractApiErrorMessage(err, 'Unable to load snapshot dossier'));
    } finally {
      setLoading(false);
    }
  }, [snapshotId, user?.role, selectedAuditorId]);

  useEffect(() => {
    loadSnapshot();
  }, [loadSnapshot]);

  const runAction = async (fn: () => Promise<void>, successMsg: string) => {
    setBusy(true);
    try {
      await fn();
      showToast(successMsg, 'success');
      await loadSnapshot();
    } catch (err) {
      showToast(extractApiErrorMessage(err, 'Action failed'), 'danger');
    } finally {
      setBusy(false);
    }
  };

  const handleAttachEvidence = async (e: FormEvent) => {
    e.preventDefault();
    if (!snapshotId || !evidenceRef.trim()) return;
    await runAction(async () => {
      await attachSnapshotEvidence(snapshotId, {
        evidenceType,
        reference: evidenceRef.trim(),
        digest: evidenceDigest.trim() || undefined,
      });
      setEvidenceRef('');
      setEvidenceDigest('');
    }, 'Audit evidence attached to snapshot');
  };

  const handleSubmitReview = async (e: FormEvent) => {
    e.preventDefault();
    if (!snapshotId) return;
    await runAction(async () => {
      await submitAuditorReview(snapshotId, {
        decision: reviewDecision,
        findings: reviewFindings.trim(),
      });
    }, `Submitted auditor review (${reviewDecision})`);
  };

  const exportPackageJson = () => {
    if (!snapshot) return;
    const pkg = {
      exportedAt: new Date().toISOString(),
      snapshot,
      completeness,
      evidenceCount: evidenceList.length,
      evidenceList,
      attestations,
      merkleRoot: tree?.rootHash ?? null,
      proofsCount: proofs.length,
    };
    const blob = new Blob([JSON.stringify(pkg, null, 2)], { type: 'application/json' });
    const url = URL.createObjectURL(blob);
    const link = document.createElement('a');
    link.href = url;
    link.download = `solvexa-snapshot-dossier-${snapshot.id.slice(0, 8)}.json`;
    link.click();
    URL.revokeObjectURL(url);
  };

  if (loading && !snapshot) {
    return <LoadingSkeleton rows={5} />;
  }

  const acceptedAttestation = attestations.find((a) => a.status === 'ACCEPTED') ?? attestations[0] ?? null;

  return (
    <div className="page-stack">
      <section className="page-header">
        <div>
          <h1>Snapshot Assurance Dossier</h1>
          <p className="subtitle mono">{snapshotId}</p>
        </div>
        <div className="action-row">
          <button type="button" className="btn-secondary" disabled={!snapshot} onClick={exportPackageJson}>
            Export Dossier JSON
          </button>
          <Link to={user?.role === 'ADMIN' ? '/admin/solvency' : '/auditor'} className="button-secondary">
            Back to Workspace
          </Link>
        </div>
      </section>

      {error && <AlertBanner tone="danger">{error}</AlertBanner>}

      {snapshot && (
        <>
          <section className="kpi-grid">
            <BalanceCard
              title="Review Stage"
              value={snapshot.reviewStatus}
              status={snapshot.reviewStatus}
              subtitle={`${snapshot.accountCount} accounts · Status: ${snapshot.status}`}
            />
            <BalanceCard
              title="Committed Liabilities"
              value={formatMinorUnits(snapshot.totalLiabilitiesMinor, snapshot.currency)}
              subtitle={`Watermark #${snapshot.ledgerWatermark}`}
            />
            <BalanceCard
              title="Attested Bank Reserves"
              value={
                acceptedAttestation
                  ? formatMinorUnits(acceptedAttestation.assetAmountMinor, acceptedAttestation.currency)
                  : 'Pending'
              }
              status={acceptedAttestation?.status ?? 'PENDING'}
              subtitle={acceptedAttestation?.institution ?? 'No active attestation'}
            />
            <BalanceCard
              title="External Merkle Anchor"
              value={anchorVerify?.valid ? 'VERIFIED' : 'NOT ANCHORED'}
              status={anchorVerify?.valid ? 'ANCHORED' : 'PENDING'}
              subtitle={tree ? `Root ${tree.rootHash.slice(0, 12)}...` : 'Build Merkle first'}
            />
          </section>

          {acceptedAttestation && (
            <DualComparisonChart
              title="Snapshot Solvency Position"
              assetsMinor={acceptedAttestation.assetAmountMinor}
              liabilitiesMinor={snapshot.totalLiabilitiesMinor}
              currency={snapshot.currency}
              solvent={acceptedAttestation.assetAmountMinor >= snapshot.totalLiabilitiesMinor}
            />
          )}

          {completeness && (
            <section className="card">
              <h2>Population Completeness & Cutoff Integrity</h2>
              <dl className="status-grid" style={{ marginTop: '0.75rem' }}>
                <dt>Registry vs Included Accounts</dt>
                <dd className="num">
                  {completeness.includedAccountsCount} / {completeness.registryTotalAccounts} (Active:{' '}
                  {completeness.activeAccountsCount})
                </dd>
                <dt>Population Complete</dt>
                <dd>
                  <StatusBadge status={completeness.populationComplete ? 'VALID' : 'MISMATCH'} />
                </dd>
                <dt>Debits = Credits at Watermark</dt>
                <dd>
                  <StatusBadge status={completeness.debitsEqualCreditsAtWatermark ? 'VALID' : 'MISMATCH'} />
                </dd>
              </dl>
            </section>
          )}

          <div className="grid-2">
            {user?.role === 'ADMIN' && (
              <section className="card">
                <h2>Admin Workflow Controls</h2>
                <div className="form-stack" style={{ marginTop: '0.75rem' }}>
                  <label className="field">
                    <span>Assign Independent Auditor</span>
                    <div className="action-row">
                      <select
                        value={selectedAuditorId}
                        onChange={(e) => setSelectedAuditorId(e.target.value)}
                      >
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
                              if (snapshotId) await assignAuditor(snapshotId, selectedAuditorId);
                            },
                            'Assigned auditor to snapshot',
                          )
                        }
                      >
                        Assign
                      </button>
                    </div>
                  </label>
                  <div className="action-row">
                    <button
                      type="button"
                      className="btn-secondary"
                      disabled={busy}
                      onClick={() =>
                        runAction(
                          async () => {
                            if (snapshotId) await buildMerkleTree(snapshotId);
                          },
                          'Built Poseidon Merkle tree',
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
                            if (snapshotId && tree) await anchorMerkleRoot(snapshotId, tree.rootHash);
                          },
                          'Anchored Merkle root externally',
                        )
                      }
                    >
                      Anchor Merkle Root
                    </button>
                    <button
                      type="button"
                      className="btn-primary"
                      disabled={busy}
                      onClick={() =>
                        runAction(
                          async () => {
                            if (snapshotId) await generateZkProof(snapshotId);
                          },
                          'Generated Groth16 ZK proof',
                        )
                      }
                    >
                      Generate ZK Proof
                    </button>
                  </div>
                </div>
              </section>
            )}

            {user?.role === 'AUDITOR' && (
              <section className="card">
                <h2>Auditor Completeness Sign-Off</h2>
                <form className="form-stack" onSubmit={handleSubmitReview} style={{ marginTop: '0.75rem' }}>
                  <label className="field">
                    <span>Review Decision</span>
                    <select
                      value={reviewDecision}
                      onChange={(e) => setReviewDecision(e.target.value as ReviewDecision)}
                    >
                      <option value="APPROVED">APPROVED (Marks Snapshot Approved)</option>
                      <option value="REJECTED">REJECTED (Blocks Proof Promotion)</option>
                    </select>
                  </label>
                  <label className="field">
                    <span>Audit Findings</span>
                    <textarea
                      value={reviewFindings}
                      onChange={(e) => setReviewFindings(e.target.value)}
                      required
                    />
                  </label>
                  <div className="action-row">
                    <button type="submit" className="btn-primary" disabled={busy}>
                      Submit Audit Decision
                    </button>
                    <button
                      type="button"
                      className="btn-secondary"
                      disabled={busy || snapshot.reviewStatus !== 'APPROVED'}
                      onClick={() =>
                        runAction(
                          async () => {
                            if (snapshotId) await promoteSnapshotEligibleForProof(snapshotId);
                          },
                          'Snapshot promoted to ELIGIBLE_FOR_PROOF',
                        )
                      }
                    >
                      Promote Eligible for Proof
                    </button>
                  </div>
                </form>
              </section>
            )}

            <section className="card">
              <h2>Audit Evidence Repository ({evidenceList.length})</h2>
              <form className="form-stack" onSubmit={handleAttachEvidence} style={{ marginTop: '0.75rem' }}>
                <label className="field">
                  <span>Evidence Category</span>
                  <select
                    value={evidenceType}
                    onChange={(e) => setEvidenceType(e.target.value as EvidenceType)}
                  >
                    {EVIDENCE_TYPES.map((t) => (
                      <option key={t} value={t}>
                        {t}
                      </option>
                    ))}
                  </select>
                </label>
                <label className="field">
                  <span>Artifact URI / Reference</span>
                  <input
                    type="text"
                    value={evidenceRef}
                    onChange={(e) => setEvidenceRef(e.target.value)}
                    placeholder="s3://audit-vault/custodian-statement-2026.pdf"
                    required
                  />
                </label>
                <label className="field">
                  <span>SHA-256 Digest (Optional)</span>
                  <input
                    type="text"
                    className="mono"
                    value={evidenceDigest}
                    onChange={(e) => setEvidenceDigest(e.target.value)}
                    placeholder="Optional file hash"
                  />
                </label>
                <button type="submit" className="btn-secondary" disabled={busy}>
                  Attach Evidence Item
                </button>
              </form>
              {evidenceList.length > 0 && (
                <ul style={{ paddingLeft: '1.1rem', marginTop: '0.85rem' }}>
                  {evidenceList.map((ev) => (
                    <li key={ev.id} style={{ marginBottom: '0.35rem' }}>
                      <StatusBadge status="VALID" label={ev.evidenceType} />{' '}
                      <span className="mono">{ev.reference}</span>
                    </li>
                  ))}
                </ul>
              )}
            </section>
          </div>

          <section className="card">
            <div className="kpi-top" style={{ marginBottom: '0.85rem' }}>
              <h2>Merkle Sum Tree Visualization</h2>
              {snapshotId && (
                <button
                  type="button"
                  className="btn-secondary btn-sm"
                  disabled={busy}
                  onClick={() =>
                    runAction(
                      async () => {
                        setAnchorCompare(await compareMerkleWithAnchor(snapshotId));
                      },
                      'Compared live Merkle root against external anchor',
                    )
                  }
                >
                  Verify Root Against External Anchor
                </button>
              )}
            </div>
            {anchorCompare && (
              <AlertBanner tone={anchorCompare.valid ? 'success' : 'danger'}>
                Anchor Match: <strong>{String(anchorCompare.valid)}</strong> — Root{' '}
                <span className="mono">{anchorCompare.recomputedRootHash}</span> ({anchorCompare.message})
              </AlertBanner>
            )}
            {snapshotId && <MerkleTreeExplorer snapshotId={snapshotId} currency={snapshot.currency} />}
          </section>

          <section className="card">
            <h2>Bank Attestations & Groth16 Proofs</h2>
            <div className="grid-2" style={{ marginTop: '0.75rem' }}>
              <div>
                <h3>Attestations ({attestations.length})</h3>
                {attestations.map((att) => (
                  <div key={att.id} className="status-panel">
                    <div className="kpi-top">
                      <strong>{att.institution}</strong>
                      <StatusBadge status={att.status} />
                    </div>
                    <div className="num" style={{ marginTop: 4 }}>
                      {formatMinorUnits(att.assetAmountMinor, att.currency)}
                    </div>
                    {user?.role === 'ADMIN' && att.status === 'ACCEPTED' && (
                      <button
                        type="button"
                        className="btn-danger btn-sm"
                        style={{ marginTop: 6 }}
                        onClick={() =>
                          runAction(
                            async () => {
                              await revokeBankAttestation(att.id, 'Superseded by admin review');
                            },
                            'Revoked attestation',
                          )
                        }
                      >
                        Revoke Attestation
                      </button>
                    )}
                  </div>
                ))}
              </div>
              <div>
                <h3>Generated Proofs ({proofs.length})</h3>
                {proofs.map((p) => (
                  <div key={p.id} className="status-panel">
                    <div className="kpi-top">
                      <span className="mono">{p.id.slice(0, 12)}...</span>
                      <StatusBadge status={p.status} />
                    </div>
                    <div style={{ marginTop: 6 }}>
                      <Link to={`/verify?proofId=${p.id}`} className="button-link btn-sm">
                        Verify in Proof Verifier
                      </Link>
                    </div>
                  </div>
                ))}
              </div>
            </div>
          </section>
        </>
      )}
    </div>
  );
}
