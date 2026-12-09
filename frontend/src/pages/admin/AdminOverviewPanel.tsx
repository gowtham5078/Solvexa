import { useCallback, useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import {
  anchorAuditCheckpoint,
  extractApiErrorMessage,
  fetchAdminAnalytics,
  fetchReconciliationReport,
  generateSnapshot,
} from '../../api/client';
import { AlertBanner } from '../../components/AlertBanner';
import { BalanceCard } from '../../components/BalanceCard';
import { LoadingSkeleton } from '../../components/LoadingSkeleton';
import {
  CoverageTrendChart,
  DualComparisonChart,
  GroupedBarChart,
} from '../../components/SvgCharts';
import { useToast } from '../../context/ToastContext';
import type { AdminAnalyticsResponse, ReconciliationReportResponse } from '../../types/api';
import { formatMinorUnits } from '../../utils/currency';

export function AdminOverviewPanel() {
  const { showToast } = useToast();
  const [analytics, setAnalytics] = useState<AdminAnalyticsResponse | null>(null);
  const [reconciliation, setReconciliation] = useState<ReconciliationReportResponse | null>(null);
  const [loading, setLoading] = useState(true);
  const [busyAction, setBusyAction] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const load = useCallback(async () => {
    setLoading(true);
    try {
      const [analyticsRes, reconRes] = await Promise.all([
        fetchAdminAnalytics('INR', 14),
        fetchReconciliationReport('INR'),
      ]);
      setAnalytics(analyticsRes);
      setReconciliation(reconRes);
      setError(null);
    } catch (err) {
      setError(extractApiErrorMessage(err, 'Unable to load admin operations analytics'));
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    load();
  }, [load]);

  const handleQuickSnapshot = async () => {
    setBusyAction(true);
    try {
      const snap = await generateSnapshot('INR', 'Admin operations scheduled snapshot');
      showToast(`Generated snapshot ${snap.id.slice(0, 8)}...`, 'success');
      await load();
    } catch (err) {
      showToast(extractApiErrorMessage(err, 'Failed to generate snapshot'), 'danger');
    } finally {
      setBusyAction(false);
    }
  };

  const handleAnchorCheckpoint = async () => {
    setBusyAction(true);
    try {
      const cp = await anchorAuditCheckpoint();
      showToast(`Anchored audit checkpoint #${cp.latestSequence}`, 'success');
      await load();
    } catch (err) {
      showToast(extractApiErrorMessage(err, 'Failed to anchor checkpoint'), 'danger');
    } finally {
      setBusyAction(false);
    }
  };

  if (loading && !analytics) {
    return <LoadingSkeleton rows={5} />;
  }

  const verifiedAssetsMinor =
    analytics?.latestAttestedAssetsMinor ?? analytics?.totalInternalBankAssetsMinor ?? 0;

  return (
    <div className="page-stack">
      {error && <AlertBanner tone="danger">{error}</AlertBanner>}

      <section className="card">
        <div className="kpi-top">
          <div>
            <h2>Executive Operations Actions</h2>
            <p className="subtitle">Trigger financial snapshots, checkpoints, or navigate directly to subsystems.</p>
          </div>
          <div className="action-row">
            <button type="button" className="btn-primary" disabled={busyAction} onClick={handleQuickSnapshot}>
              {busyAction ? 'Working...' : 'Generate Snapshot'}
            </button>
            <button type="button" className="btn-secondary" disabled={busyAction} onClick={handleAnchorCheckpoint}>
              Anchor Audit Checkpoint
            </button>
            <Link to="/admin/solvency" className="button-secondary">
              Solvency & Proofs Console
            </Link>
          </div>
        </div>
      </section>

      {analytics && (
        <>
          <section className="kpi-grid">
            <BalanceCard
              title="Customer Liabilities"
              value={formatMinorUnits(analytics.totalLiabilitiesMinor, analytics.currency)}
              subtitle={`System Debit/Credit Equiv: ${reconciliation?.debitsEqualCredits ? 'BALANCED' : 'CHECK'}`}
              status={reconciliation?.debitsEqualCredits ? 'VERIFIED' : 'MISMATCH'}
            />
            <BalanceCard
              title="Latest Verified Assets"
              value={formatMinorUnits(verifiedAssetsMinor, analytics.currency)}
              subtitle={
                analytics.latestSnapshot
                  ? `Snapshot review: ${analytics.latestSnapshot.reviewStatus}`
                  : 'Derived from internal bank cash ledger'
              }
              status={analytics.latestProof?.status ?? 'PENDING'}
            />
            <BalanceCard
              title="Custody Accounts"
              value={`${analytics.activeAccounts} / ${analytics.totalAccounts}`}
              subtitle={`Frozen: ${analytics.frozenAccounts} · Closed: ${analytics.closedAccounts}`}
            />
            <BalanceCard
              title="Pending Audit Reviews"
              value={String(analytics.pendingAuditReviews)}
              subtitle={`${analytics.totalTransactions} transactions · ${analytics.totalCustomers} customers`}
              status={analytics.pendingAuditReviews > 0 ? 'ASSIGNED' : 'COMPLETED'}
            />
          </section>

          <div className="grid-2">
            <DualComparisonChart
              title="Reserves vs Liabilities Position"
              assetsMinor={verifiedAssetsMinor}
              liabilitiesMinor={analytics.totalLiabilitiesMinor}
              currency={analytics.currency}
              solvent={verifiedAssetsMinor >= analytics.totalLiabilitiesMinor}
            />
            <CoverageTrendChart
              title="Historical Solvency Coverage Ratio (%)"
              points={analytics.snapshotHistory.map((t) => ({
                label: new Date(t.createdAt).toLocaleDateString(),
                ratioPercent: t.coveragePercent,
              }))}
            />
          </div>

          <GroupedBarChart
            title="14-Day Settlement Volume (Deposits vs Withdrawals)"
            subtitle="Daily settled inflows vs outflows derived from ledger transactions"
            data={analytics.dailyFlows.map((d) => ({
              label: d.date,
              primaryMinor: d.depositsMinor,
              secondaryMinor: d.withdrawalsMinor,
            }))}
            primaryLabel="Deposits"
            secondaryLabel="Withdrawals"
            currency={analytics.currency}
          />
        </>
      )}
    </div>
  );
}
