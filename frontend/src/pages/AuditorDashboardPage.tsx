import { useCallback, useEffect, useState } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import {
  extractApiErrorMessage,
  fetchAuditCheckpoints,
  fetchExternalAnchors,
  fetchMerkleTree,
  fetchMyAssignments,
  fetchProofsForSnapshot,
  fetchProofVerifications,
  fetchSnapshotAttestations,
  fetchSnapshotEvidence,
  fetchSnapshotReconciliationForAuditor,
  fetchSnapshots,
  fetchTrustedBankKeys,
} from '../api/client';
import { AlertBanner } from '../components/AlertBanner';
import { BalanceCard } from '../components/BalanceCard';
import { EmptyState } from '../components/EmptyState';
import { LoadingSkeleton } from '../components/LoadingSkeleton';
import { MerkleTreeExplorer } from '../components/MerkleTreeExplorer';
import { StatusBadge } from '../components/StatusBadge';
import { CoverageTrendChart, DualComparisonChart } from '../components/SvgCharts';
import type {
  AuditCheckpointResponse,
  AuditEvidenceResponse,
  AuditorAssignmentResponse,
  BankAttestationResponse,
  BankTrustedKeyResponse,
  ExternalAnchorResponse,
  MerkleTreeResponse,
  ProofRecordResponse,
  ProofVerificationResponse,
  ReconciliationReportResponse,
  SnapshotResponse,
} from '../types/api';
import { formatMinorUnits } from '../utils/currency';

export type AuditorSection =
  | 'overview'
  | 'reports'
  | 'snapshots'
  | 'merkle'
  | 'attestations'
  | 'evidence'
  | 'history';

const AUDITOR_TABS: Array<{ key: AuditorSection; label: string; path: string }> = [
  { key: 'overview', label: 'Audit Overview', path: '/auditor' },
  { key: 'reports', label: 'Solvency Reports', path: '/auditor/reports' },
  { key: 'snapshots', label: 'Snapshot Explorer', path: '/auditor/snapshots' },
  { key: 'merkle', label: 'Merkle Tree Explorer', path: '/auditor/merkle' },
  { key: 'attestations', label: 'Bank Attestations', path: '/auditor/attestations' },
  { key: 'evidence', label: 'Evidence Repository', path: '/auditor/evidence' },
  { key: 'history', label: 'Verification History', path: '/auditor/history' },
];

interface EnrichedSnapshotRow {
  snapshot: SnapshotResponse;
  assignment: AuditorAssignmentResponse | null;
  tree: MerkleTreeResponse | null;
  anchor: ExternalAnchorResponse | null;
  attestation: BankAttestationResponse | null;
  allAttestations: BankAttestationResponse[];
  proof: ProofRecordResponse | null;
}

export function AuditorDashboardPage({ section = 'overview' }: { section?: AuditorSection }) {
  const navigate = useNavigate();
  const [rows, setRows] = useState<EnrichedSnapshotRow[]>([]);
  const [checkpoints, setCheckpoints] = useState<AuditCheckpointResponse[]>([]);
  const [trustedKeys, setTrustedKeys] = useState<BankTrustedKeyResponse[]>([]);
  const [selectedSnapshotId, setSelectedSnapshotId] = useState('');
  const [reconciliation, setReconciliation] = useState<ReconciliationReportResponse | null>(null);
  const [evidenceItems, setEvidenceItems] = useState<AuditEvidenceResponse[]>([]);
  const [verificationRuns, setVerificationRuns] = useState<ProofVerificationResponse[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);

  const loadAuditorPortal = useCallback(async () => {
    setLoading(true);
    try {
      const [assignments, snapshots, anchors, cpList, keyList] = await Promise.all([
        fetchMyAssignments(),
        fetchSnapshots('INR'),
        fetchExternalAnchors().catch(() => []),
        fetchAuditCheckpoints().catch(() => []),
        fetchTrustedBankKeys().catch(() => []),
      ]);
      setCheckpoints(cpList);
      setTrustedKeys(keyList);

      const assignmentMap = new Map(assignments.map((a) => [a.snapshotId, a]));
      const anchorMap = new Map(anchors.map((a) => [a.snapshotId, a]));

      const enriched = await Promise.all(
        snapshots.map(async (snap) => {
          const [tree, attestations, proofs] = await Promise.all([
            fetchMerkleTree(snap.id).catch(() => null),
            fetchSnapshotAttestations(snap.id).catch(() => []),
            fetchProofsForSnapshot(snap.id).catch(() => []),
          ]);
          const accepted = attestations.find((a) => a.status === 'ACCEPTED') ?? attestations[0] ?? null;
          return {
            snapshot: snap,
            assignment: assignmentMap.get(snap.id) ?? null,
            tree,
            anchor: anchorMap.get(snap.id) ?? null,
            attestation: accepted,
            allAttestations: attestations,
            proof: proofs[0] ?? null,
          };
        }),
      );
      setRows(enriched);
      if (enriched.length > 0 && !selectedSnapshotId) {
        const firstAssigned = enriched.find((r) => r.assignment !== null) ?? enriched[0];
        setSelectedSnapshotId(firstAssigned.snapshot.id);
      }
      setError(null);
    } catch (err) {
      setError(extractApiErrorMessage(err, 'Unable to load auditor workspace'));
    } finally {
      setLoading(false);
    }
  }, [selectedSnapshotId]);

  useEffect(() => {
    loadAuditorPortal();
  }, [loadAuditorPortal]);

  useEffect(() => {
    if (!selectedSnapshotId) {
      setReconciliation(null);
      setEvidenceItems([]);
      setVerificationRuns([]);
      return;
    }
    const targetRow = rows.find((r) => r.snapshot.id === selectedSnapshotId);
    if (section === 'reports') {
      fetchSnapshotReconciliationForAuditor(selectedSnapshotId)
        .then(setReconciliation)
        .catch(() => setReconciliation(null));
    }
    if (section === 'evidence') {
      fetchSnapshotEvidence(selectedSnapshotId)
        .then(setEvidenceItems)
        .catch(() => setEvidenceItems([]));
    }
    if (section === 'history' && targetRow?.proof) {
      fetchProofVerifications(targetRow.proof.id)
        .then(setVerificationRuns)
        .catch(() => setVerificationRuns([]));
    } else if (section === 'history') {
      setVerificationRuns([]);
    }
  }, [selectedSnapshotId, section, rows]);

  const exportSolvencyJsonReport = () => {
    const payload = {
      generatedAt: new Date().toISOString(),
      auditorPrivacyMode: 'ZERO_KNOWLEDGE_LEAF_REDACTED',
      snapshots: rows.map((r) => ({
        snapshotId: r.snapshot.id,
        currency: r.snapshot.currency,
        status: r.snapshot.status,
        reviewStatus: r.snapshot.reviewStatus,
        totalLiabilitiesMinor: r.snapshot.totalLiabilitiesMinor,
        attestedAssetsMinor: r.attestation?.assetAmountMinor ?? null,
        merkleRoot: r.tree?.rootHash ?? null,
        externallyAnchored: Boolean(r.anchor),
        proofStatus: r.proof?.status ?? null,
        proofId: r.proof?.id ?? null,
      })),
      auditCheckpointsCount: checkpoints.length,
    };
    const blob = new Blob([JSON.stringify(payload, null, 2)], { type: 'application/json' });
    const url = URL.createObjectURL(blob);
    const link = document.createElement('a');
    link.href = url;
    link.download = `solvexa-auditor-report-${new Date().toISOString().slice(0, 10)}.json`;
    link.click();
    URL.revokeObjectURL(url);
  };

  const assignedRows = rows.filter((r) => r.assignment !== null);
  const latestWithProof = rows.find((r) => r.proof !== null) ?? rows[0] ?? null;
  const activeRow = rows.find((r) => r.snapshot.id === selectedSnapshotId) ?? rows[0] ?? null;

  const trendPoints = rows
    .filter((r) => r.attestation && r.snapshot.totalLiabilitiesMinor > 0)
    .slice(0, 10)
    .reverse()
    .map((r) => ({
      label: new Date(r.snapshot.createdAt).toLocaleDateString(),
      ratioPercent:
        ((r.attestation?.assetAmountMinor ?? 0) / r.snapshot.totalLiabilitiesMinor) * 100,
    }));

  return (
    <div className="page-stack">
      <section className="page-header">
        <div>
          <h1>Independent Auditor Workspace</h1>
          <p className="subtitle">
            Read-only cryptographic assurance workspace: audit reserve sufficiency, Merkle Sum Trees,
            bank Ed25519 attestations, and Groth16 zero-knowledge solvency proofs.
          </p>
        </div>
        <div className="action-row">
          <button
            type="button"
            className="btn-secondary"
            disabled={rows.length === 0}
            onClick={exportSolvencyJsonReport}
          >
            Export Audit Report (JSON)
          </button>
          <Link to="/verify" className="button-link">
            Independent ZK Verifier
          </Link>
        </div>
      </section>

      <AlertBanner tone="info" title="Zero-Knowledge Customer Privacy Enforced">
        Customer account balances and individual ledger rows are masked from Auditor access. Solvency is
        verified strictly via total liability sums, Poseidon Merkle commitments, Ed25519 bank attestations,
        and Groth16 proofs.
      </AlertBanner>

      <nav className="tabs-bar" aria-label="Auditor workspace sections">
        {AUDITOR_TABS.map((tab) => (
          <button
            key={tab.key}
            type="button"
            className={`tab-btn${section === tab.key ? ' active' : ''}`}
            onClick={() => navigate(tab.path)}
          >
            {tab.label}
          </button>
        ))}
      </nav>

      {error && <AlertBanner tone="danger">{error}</AlertBanner>}

      {loading && rows.length === 0 ? (
        <LoadingSkeleton rows={5} />
      ) : (
        <>
          {section === 'overview' && (
            <>
              <section className="kpi-grid">
                <BalanceCard
                  title="Assigned Reviews"
                  value={String(assignedRows.length)}
                  subtitle={`${rows.length} total platform snapshots`}
                />
                <BalanceCard
                  title="Latest Bank Reserves"
                  value={
                    latestWithProof?.attestation
                      ? formatMinorUnits(latestWithProof.attestation.assetAmountMinor, 'INR')
                      : 'Pending'
                  }
                  status={latestWithProof?.attestation?.status ?? 'PENDING'}
                  subtitle={latestWithProof?.attestation?.institution ?? 'Awaiting bank signature'}
                />
                <BalanceCard
                  title="Committed Liabilities"
                  value={
                    latestWithProof
                      ? formatMinorUnits(latestWithProof.snapshot.totalLiabilitiesMinor, 'INR')
                      : '—'
                  }
                  subtitle={
                    latestWithProof
                      ? `${latestWithProof.snapshot.accountCount} included accounts`
                      : 'No snapshots'
                  }
                />
                <BalanceCard
                  title="Latest ZK Solvency"
                  value={latestWithProof?.proof ? latestWithProof.proof.status : 'Not Generated'}
                  status={latestWithProof?.proof?.status ?? 'PENDING'}
                  subtitle={`${checkpoints.length} anchored audit checkpoints`}
                />
              </section>

              {latestWithProof && latestWithProof.attestation && (
                <div className="grid-2">
                  <DualComparisonChart
                    title="Latest Solvency Coverage (Assets >= Liabilities)"
                    assetsMinor={latestWithProof.attestation.assetAmountMinor}
                    liabilitiesMinor={latestWithProof.snapshot.totalLiabilitiesMinor}
                    currency="INR"
                    solvent={
                      latestWithProof.attestation.assetAmountMinor >=
                      latestWithProof.snapshot.totalLiabilitiesMinor
                    }
                  />
                  <CoverageTrendChart title="Snapshot Coverage Ratio Trend (%)" points={trendPoints} />
                </div>
              )}

              <section className="card">
                <h2>My Assigned Audit Engagements ({assignedRows.length})</h2>
                {assignedRows.length === 0 ? (
                  <EmptyState
                    title="No active assignments"
                    description="An administrator assigns snapshots to your Auditor account before completeness review and evidence sign-off."
                  />
                ) : (
                  <div className="table-wrap" style={{ marginTop: '0.75rem' }}>
                    <table className="data-table">
                      <thead>
                        <tr>
                          <th>Snapshot</th>
                          <th>Liabilities</th>
                          <th>Review Stage</th>
                          <th>Assignment</th>
                          <th>Proof</th>
                          <th>Action</th>
                        </tr>
                      </thead>
                      <tbody>
                        {assignedRows.map(({ snapshot, assignment, proof }) => (
                          <tr key={snapshot.id}>
                            <td className="mono">{snapshot.id.slice(0, 12)}...</td>
                            <td className="num">
                              {formatMinorUnits(snapshot.totalLiabilitiesMinor, snapshot.currency)}
                            </td>
                            <td>
                              <StatusBadge status={snapshot.reviewStatus} />
                            </td>
                            <td>
                              <StatusBadge status={assignment?.assignmentStatus ?? 'PENDING'} />
                            </td>
                            <td>
                              {proof ? <StatusBadge status={proof.status} /> : <span className="helper-text">Pending</span>}
                            </td>
                            <td>
                              <Link to={`/snapshots/${snapshot.id}`} className="button-link btn-sm">
                                Review & Sign Off
                              </Link>
                            </td>
                          </tr>
                        ))}
                      </tbody>
                    </table>
                  </div>
                )}
              </section>
            </>
          )}

          {section === 'snapshots' && (
            <section className="card">
              <h2>All Snapshot Solvency Dossiers ({rows.length})</h2>
              <p className="subtitle" style={{ marginBottom: '0.85rem' }}>
                Select any snapshot to inspect population completeness, attach audit evidence, review Merkle
                commitments, and record sign-off decisions.
              </p>
              <div className="table-wrap">
                <table className="data-table">
                  <thead>
                    <tr>
                      <th>Snapshot</th>
                      <th className="num">Liabilities</th>
                      <th className="num">Attested Assets</th>
                      <th>Review Status</th>
                      <th>Anchor</th>
                      <th>ZK Proof</th>
                      <th>Details</th>
                    </tr>
                  </thead>
                  <tbody>
                    {rows.map(({ snapshot, anchor, attestation, proof }) => (
                      <tr key={snapshot.id}>
                        <td className="mono">{snapshot.id.slice(0, 12)}...</td>
                        <td className="num">
                          {formatMinorUnits(snapshot.totalLiabilitiesMinor, snapshot.currency)}
                        </td>
                        <td className="num">
                          {attestation
                            ? formatMinorUnits(attestation.assetAmountMinor, attestation.currency)
                            : 'Missing'}
                        </td>
                        <td>
                          <StatusBadge status={snapshot.reviewStatus} />
                        </td>
                        <td>
                          <StatusBadge status={anchor ? 'ANCHORED' : 'PENDING'} label={anchor ? 'WORM' : 'NONE'} />
                        </td>
                        <td>{proof ? <StatusBadge status={proof.status} /> : 'None'}</td>
                        <td>
                          <Link to={`/snapshots/${snapshot.id}`} className="button-secondary btn-sm">
                            Open Dossier
                          </Link>
                        </td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            </section>
          )}

          {section === 'merkle' && (
            <section className="card">
              <div className="kpi-top" style={{ marginBottom: '0.85rem' }}>
                <div>
                  <h2>Interactive Merkle Sum Tree Explorer</h2>
                  <p className="subtitle">
                    Inspect Poseidon tree layers and verify subtree sum aggregation with customer leaf balances masked.
                  </p>
                </div>
                <label className="field" style={{ minWidth: 260 }}>
                  <span>Snapshot</span>
                  <select value={selectedSnapshotId} onChange={(e) => setSelectedSnapshotId(e.target.value)}>
                    {rows.map((r) => (
                      <option key={r.snapshot.id} value={r.snapshot.id}>
                        {r.snapshot.id.slice(0, 8)}... ({r.snapshot.reviewStatus})
                      </option>
                    ))}
                  </select>
                </label>
              </div>
              {selectedSnapshotId ? (
                <MerkleTreeExplorer snapshotId={selectedSnapshotId} />
              ) : (
                <EmptyState title="No snapshot selected" description="Create and build a snapshot first." />
              )}
            </section>
          )}

          {section === 'attestations' && (
            <div className="page-stack">
              <section className="card">
                <div className="kpi-top" style={{ marginBottom: '0.85rem' }}>
                  <div>
                    <h2>Snapshot Ed25519 Bank Attestations</h2>
                    <p className="subtitle">Verify custodian reserve assertions, signature keys, and revocation status.</p>
                  </div>
                  <label className="field" style={{ minWidth: 260 }}>
                    <span>Snapshot</span>
                    <select value={selectedSnapshotId} onChange={(e) => setSelectedSnapshotId(e.target.value)}>
                      {rows.map((r) => (
                        <option key={r.snapshot.id} value={r.snapshot.id}>
                          {r.snapshot.id.slice(0, 8)}... ({r.snapshot.reviewStatus})
                        </option>
                      ))}
                    </select>
                  </label>
                </div>
                {activeRow && activeRow.allAttestations.length > 0 ? (
                  <div className="table-wrap">
                    <table className="data-table">
                      <thead>
                        <tr>
                          <th>Institution</th>
                          <th className="num">Attested Reserves</th>
                          <th>Key ID</th>
                          <th>Issued At</th>
                          <th>Expires</th>
                          <th>Status</th>
                        </tr>
                      </thead>
                      <tbody>
                        {activeRow.allAttestations.map((att) => (
                          <tr key={att.id}>
                            <td>{att.institution}</td>
                            <td className="num">
                              <strong>{formatMinorUnits(att.assetAmountMinor, att.currency)}</strong>
                            </td>
                            <td className="mono">{att.keyId}</td>
                            <td>{new Date(att.issuedAt).toLocaleString()}</td>
                            <td>{new Date(att.expiresAt).toLocaleString()}</td>
                            <td>
                              <StatusBadge status={att.status} />
                            </td>
                          </tr>
                        ))}
                      </tbody>
                    </table>
                  </div>
                ) : (
                  <EmptyState
                    title="No attestations attached to selected snapshot"
                    description="Custodian bank reserve attestations appear once signed and submitted."
                  />
                )}
              </section>

              <section className="card">
                <h2>Registered Custodian Ed25519 Public Keys ({trustedKeys.length})</h2>
                <div className="table-wrap" style={{ marginTop: '0.75rem' }}>
                  <table className="data-table">
                    <thead>
                      <tr>
                        <th>Key ID</th>
                        <th>Institution</th>
                        <th>Valid Window</th>
                        <th>Status</th>
                      </tr>
                    </thead>
                    <tbody>
                      {trustedKeys.map((k) => (
                        <tr key={k.id}>
                          <td className="mono">{k.keyId}</td>
                          <td>{k.institution}</td>
                          <td>
                            {new Date(k.validFrom).toLocaleDateString()} —{' '}
                            {new Date(k.validUntil).toLocaleDateString()}
                          </td>
                          <td>
                            <StatusBadge status={k.status ?? (k.revoked ? 'REVOKED' : 'ACTIVE')} />
                          </td>
                        </tr>
                      ))}
                    </tbody>
                  </table>
                </div>
              </section>
            </div>
          )}

          {section === 'reports' && (
            <section className="card">
              <div className="kpi-top" style={{ marginBottom: '0.85rem' }}>
                <div>
                  <h2>Snapshot Solvency &amp; Reconciliation Report</h2>
                  <p className="subtitle">
                    Aggregate trial-balance reconciliation &amp; Bank Assets ≥ Customer Liabilities check (assigned snapshots).
                  </p>
                </div>
                <label className="field" style={{ minWidth: 260 }}>
                  <span>Snapshot</span>
                  <select value={selectedSnapshotId} onChange={(e) => setSelectedSnapshotId(e.target.value)}>
                    {rows.map((r) => (
                      <option key={r.snapshot.id} value={r.snapshot.id}>
                        {r.snapshot.id.slice(0, 8)}... ({r.snapshot.reviewStatus})
                      </option>
                    ))}
                  </select>
                </label>
              </div>
              {activeRow ? (
                <div className="page-stack">
                  {activeRow.attestation && (
                    <DualComparisonChart
                      title="Snapshot Solvency Assertion"
                      assetsMinor={activeRow.attestation.assetAmountMinor}
                      liabilitiesMinor={activeRow.snapshot.totalLiabilitiesMinor}
                      currency={activeRow.snapshot.currency}
                      solvent={activeRow.attestation.assetAmountMinor >= activeRow.snapshot.totalLiabilitiesMinor}
                    />
                  )}
                  {reconciliation ? (
                    <dl className="status-grid">
                      <dt>Ledger Balanced (Debits == Credits)</dt>
                      <dd><StatusBadge status={reconciliation.debitsEqualCredits ? 'VALID' : 'MISMATCH'} /></dd>
                      <dt>Total System Debits</dt>
                      <dd className="num">{formatMinorUnits(reconciliation.globalTotalDebitsMinor, reconciliation.currency)}</dd>
                      <dt>Total System Credits</dt>
                      <dd className="num">{formatMinorUnits(reconciliation.globalTotalCreditsMinor, reconciliation.currency)}</dd>
                      <dt>Customer Liabilities</dt>
                      <dd className="num">{formatMinorUnits(reconciliation.totalCustomerLiabilitiesMinor, reconciliation.currency)}</dd>
                      <dt>Pooled Bank Assets (Internal Ledger)</dt>
                      <dd className="num">{formatMinorUnits(reconciliation.totalBankCashAssetsMinor, reconciliation.currency)}</dd>
                    </dl>
                  ) : (
                    <AlertBanner tone="warn">
                      Reconciliation details require an active auditor assignment for this snapshot.
                    </AlertBanner>
                  )}
                </div>
              ) : (
                <EmptyState title="No snapshot selected" description="Select an assigned snapshot to view its report." />
              )}
            </section>
          )}

          {section === 'evidence' && (
            <section className="card">
              <div className="kpi-top" style={{ marginBottom: '0.85rem' }}>
                <div>
                  <h2>Audit Evidence Repository ({evidenceItems.length})</h2>
                  <p className="subtitle">Completeness proofs, registry counts, and bank reserve references.</p>
                </div>
                <label className="field" style={{ minWidth: 260 }}>
                  <span>Snapshot</span>
                  <select value={selectedSnapshotId} onChange={(e) => setSelectedSnapshotId(e.target.value)}>
                    {rows.map((r) => (
                      <option key={r.snapshot.id} value={r.snapshot.id}>
                        {r.snapshot.id.slice(0, 8)}... ({r.snapshot.reviewStatus})
                      </option>
                    ))}
                  </select>
                </label>
              </div>
              {evidenceItems.length === 0 ? (
                <EmptyState
                  title="No evidence items loaded"
                  description="Only assigned snapshots expose evidence artifacts; open an assigned snapshot dossier to attach new items."
                />
              ) : (
                <div className="table-wrap">
                  <table className="data-table">
                    <thead>
                      <tr>
                        <th>Type</th>
                        <th>Reference</th>
                        <th>Content Digest</th>
                        <th>Attached At</th>
                      </tr>
                    </thead>
                    <tbody>
                      {evidenceItems.map((ev) => (
                        <tr key={ev.id}>
                          <td><StatusBadge status="VERIFIED" label={ev.evidenceType} /></td>
                          <td>{ev.reference}</td>
                          <td className="mono">{ev.digest.slice(0, 18)}...</td>
                          <td>{new Date(ev.attachedAt).toLocaleString()}</td>
                        </tr>
                      ))}
                    </tbody>
                  </table>
                </div>
              )}
            </section>
          )}

          {section === 'history' && (
            <section className="card">
              <div className="kpi-top" style={{ marginBottom: '0.85rem' }}>
                <div>
                  <h2>ZK Proof Verification History ({verificationRuns.length})</h2>
                  <p className="subtitle">Immutable verification log for the selected snapshot’s Groth16 proof.</p>
                </div>
                <label className="field" style={{ minWidth: 260 }}>
                  <span>Snapshot</span>
                  <select value={selectedSnapshotId} onChange={(e) => setSelectedSnapshotId(e.target.value)}>
                    {rows.map((r) => (
                      <option key={r.snapshot.id} value={r.snapshot.id}>
                        {r.snapshot.id.slice(0, 8)}... ({r.snapshot.reviewStatus})
                      </option>
                    ))}
                  </select>
                </label>
              </div>
              {verificationRuns.length === 0 ? (
                <EmptyState
                  title="No verification history for selected snapshot"
                  description="Generate and verify a ZK proof for this snapshot to inspect run history."
                />
              ) : (
                <div className="table-wrap">
                  <table className="data-table">
                    <thead>
                      <tr>
                        <th>Verified At</th>
                        <th>Circuit / VKey</th>
                        <th>Outcome</th>
                        <th>Details</th>
                      </tr>
                    </thead>
                    <tbody>
                      {verificationRuns.map((run) => (
                        <tr key={run.verificationId}>
                          <td>{new Date(run.verifiedAt).toLocaleString()}</td>
                          <td className="mono">{run.circuitVersion} / {run.vkeyVersion}</td>
                          <td><StatusBadge status={run.outcome} /></td>
                          <td>{run.details}</td>
                        </tr>
                      ))}
                    </tbody>
                  </table>
                </div>
              )}
            </section>
          )}
        </>
      )}
    </div>
  );
}
