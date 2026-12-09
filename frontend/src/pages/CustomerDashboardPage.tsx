import { useCallback, useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import {
  createAccount,
  extractApiErrorMessage,
  fetchAccountBalance,
  fetchCustomerInclusionProof,
  fetchCustomerSummary,
  fetchMyAccounts,
  fetchMyTransactionsPaged,
  fetchPublishedProofs,
  verifyMerkleInclusionProof,
} from '../api/client';
import { AlertBanner } from '../components/AlertBanner';
import { BalanceCard } from '../components/BalanceCard';
import { EmptyState } from '../components/EmptyState';
import { LoadingSkeleton } from '../components/LoadingSkeleton';
import { StatusBadge } from '../components/StatusBadge';
import { GroupedBarChart } from '../components/SvgCharts';
import { TransactionTable } from '../components/TransactionTable';
import { useAuth } from '../context/AuthContext';
import { useToast } from '../context/ToastContext';
import type {
  AccountBalanceResponse,
  AccountResponse,
  CustomerTransactionSummaryResponse,
  MerkleInclusionProofResponse,
  ProofRecordResponse,
  ProofVerificationResult,
  TransactionResponse,
} from '../types/api';
import { formatMinorUnits } from '../utils/currency';

export function CustomerDashboardPage() {
  const { user } = useAuth();
  const { showToast } = useToast();

  const [accounts, setAccounts] = useState<AccountResponse[]>([]);
  const [balances, setBalances] = useState<Record<string, AccountBalanceResponse>>({});
  const [summary, setSummary] = useState<CustomerTransactionSummaryResponse | null>(null);
  const [recentTransactions, setRecentTransactions] = useState<TransactionResponse[]>([]);
  const [publishedProofs, setPublishedProofs] = useState<ProofRecordResponse[]>([]);
  const [selectedAccountId, setSelectedAccountId] = useState<string>('');
  const [selectedSnapshotId, setSelectedSnapshotId] = useState<string>('');
  const [inclusionProof, setInclusionProof] = useState<MerkleInclusionProofResponse | null>(null);
  const [inclusionVerification, setInclusionVerification] = useState<ProofVerificationResult | null>(null);
  const [verifyingInclusion, setVerifyingInclusion] = useState(false);
  const [inclusionError, setInclusionError] = useState<string | null>(null);
  const [loading, setLoading] = useState(true);
  const [creating, setCreating] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const loadDashboard = useCallback(async () => {
    setLoading(true);
    try {
      const [accList, summaryData, pagedTx, proofs] = await Promise.all([
        fetchMyAccounts(),
        fetchCustomerSummary().catch(() => null),
        fetchMyTransactionsPaged({ page: 0, size: 5 }).catch(() => null),
        fetchPublishedProofs().catch(() => []),
      ]);
      setAccounts(accList);
      setSummary(summaryData);
      setRecentTransactions(pagedTx?.content ?? []);
      setPublishedProofs(proofs);

      if (accList.length > 0 && !selectedAccountId) {
        setSelectedAccountId(accList[0].id);
      }
      if (proofs.length > 0 && !selectedSnapshotId) {
        setSelectedSnapshotId(proofs[0].snapshotId);
      }

      const balEntries = await Promise.all(
        accList.map(async (acc) => {
          try {
            const bal = await fetchAccountBalance(acc.id);
            return [acc.id, bal] as const;
          } catch {
            return null;
          }
        }),
      );
      const map: Record<string, AccountBalanceResponse> = {};
      for (const entry of balEntries) {
        if (entry) {
          map[entry[0]] = entry[1];
        }
      }
      setBalances(map);
      setError(null);
    } catch (err) {
      setError(extractApiErrorMessage(err, 'Unable to load customer dashboard'));
    } finally {
      setLoading(false);
    }
  }, [selectedAccountId, selectedSnapshotId]);

  useEffect(() => {
    loadDashboard();
  }, [loadDashboard]);

  const handleCreateAccount = async () => {
    setCreating(true);
    setError(null);
    try {
      const created = await createAccount('INR');
      showToast(`Opened INR account ${created.accountNumber}`, 'success');
      await loadDashboard();
    } catch (err) {
      setError(extractApiErrorMessage(err, 'Unable to create account'));
    } finally {
      setCreating(false);
    }
  };

  const handleVerifyInclusion = async () => {
    if (!selectedSnapshotId || !selectedAccountId) return;
    setVerifyingInclusion(true);
    setInclusionError(null);
    setInclusionProof(null);
    setInclusionVerification(null);
    try {
      const proof = await fetchCustomerInclusionProof(selectedSnapshotId, selectedAccountId);
      const result = await verifyMerkleInclusionProof(proof);
      setInclusionProof(proof);
      setInclusionVerification(result);
    } catch (err) {
      setInclusionError(
        extractApiErrorMessage(err, 'Account was not included in the selected snapshot or Merkle tree'),
      );
    } finally {
      setVerifyingInclusion(false);
    }
  };

  const totalBalanceMinor =
    summary?.totalBalanceMinor ??
    accounts.reduce((sum, acc) => sum + (balances[acc.id]?.balanceMinor ?? 0), 0);
  const activeAccountCount = accounts.filter((a) => a.status === 'ACTIVE').length;
  const latestProof = publishedProofs[0] ?? null;

  return (
    <div className="page-stack">
      <section className="page-header">
        <div>
          <h1>Customer Portal</h1>
          <p className="subtitle">
            Welcome back, <strong>{user?.name}</strong> ({user?.email})
          </p>
        </div>
        <div className="action-row">
          <Link to="/deposit" className="button-secondary">
            Deposit
          </Link>
          <Link to="/withdraw" className="button-secondary">
            Withdraw
          </Link>
          <Link to="/transfer" className="button-secondary">
            Transfer
          </Link>
          <Link to="/statements" className="button-secondary">
            Statements
          </Link>
          <button type="button" className="btn-primary" onClick={handleCreateAccount} disabled={creating}>
            {creating ? 'Opening...' : '+ Open INR Account'}
          </button>
        </div>
      </section>

      {error && <AlertBanner tone="danger">{error}</AlertBanner>}

      <section className="kpi-grid">
        <BalanceCard
          title="Total Portfolio Balance"
          value={formatMinorUnits(totalBalanceMinor, 'INR')}
          subtitle={`Across ${accounts.length} account(s) (${activeAccountCount} active)`}
          status={activeAccountCount > 0 ? 'ACTIVE' : 'PENDING'}
        />
        <BalanceCard
          title="Monthly Deposits"
          value={formatMinorUnits(summary?.monthlyDepositsMinor ?? 0, 'INR')}
          subtitle={`${summary?.totalTransactionCount ?? 0} total ledger transactions`}
        />
        <BalanceCard
          title="Monthly Withdrawals"
          value={formatMinorUnits(summary?.monthlyWithdrawalsMinor ?? 0, 'INR')}
          subtitle="Current cycle settled outflows"
        />
        <BalanceCard
          title="Custody Solvency Proof"
          value={latestProof ? latestProof.status.replace('_', ' ') : 'No Proof Yet'}
          status={latestProof?.status ?? 'PENDING'}
          subtitle={
            latestProof
              ? `Assets ${formatMinorUnits(latestProof.attestedAssetsMinor, 'INR')} vs Liab ${formatMinorUnits(latestProof.totalLiabilitiesMinor, 'INR')}`
              : 'Awaiting next attestation & ZK proof cycle'
          }
          footer={<Link to="/verify">Verify proof independently</Link>}
        />
      </section>

      <div className="grid-2">
        <GroupedBarChart
          title="Monthly Cash Flow"
          subtitle="Deposits vs Withdrawals aggregated from settled transactions"
          data={(summary?.monthlyBuckets ?? []).map((m) => ({
            label: m.month,
            primaryMinor: m.depositsMinor,
            secondaryMinor: m.withdrawalsMinor,
          }))}
          primaryLabel="Deposits"
          secondaryLabel="Withdrawals"
        />

        <section className="card">
          <div className="kpi-top" style={{ marginBottom: '0.65rem' }}>
            <div>
              <h2>Latest Published Solvency Proof</h2>
              <p className="subtitle">Cryptographic verification of full reserve backing.</p>
            </div>
            {latestProof && <StatusBadge status={latestProof.status} />}
          </div>
          {latestProof ? (
            <dl className="status-grid" style={{ marginTop: '0.5rem' }}>
              <dt>Snapshot Reference</dt>
              <dd className="mono">{latestProof.snapshotId}</dd>
              <dt>Circuit</dt>
              <dd className="mono">{latestProof.circuitVersion}</dd>
              <dt>Verified Bank Assets</dt>
              <dd className="num">{formatMinorUnits(latestProof.attestedAssetsMinor, 'INR')}</dd>
              <dt>Committed Liabilities</dt>
              <dd className="num">{formatMinorUnits(latestProof.totalLiabilitiesMinor, 'INR')}</dd>
              <dt>Merkle Root</dt>
              <dd className="mono">{latestProof.merkleRoot.slice(0, 28)}...</dd>
            </dl>
          ) : (
            <EmptyState
              title="No published solvency proof"
              description="Proofs appear here after snapshot reconciliation, bank attestation, and Groth16 generation."
            />
          )}
        </section>
      </div>

      <section className="card">
        <div className="kpi-top" style={{ marginBottom: '0.85rem' }}>
          <div>
            <h2>Your Custody Accounts</h2>
            <p className="subtitle">Balances derived strictly from immutable double-entry ledger entries.</p>
          </div>
        </div>
        {loading ? (
          <LoadingSkeleton rows={3} />
        ) : accounts.length === 0 ? (
          <EmptyState
            title="No financial accounts yet"
            description="Open an INR custody account to deposit funds, transfer balances, and verify Merkle inclusion."
            action={
              <button type="button" className="btn-primary" onClick={handleCreateAccount} disabled={creating}>
                + Open INR Account
              </button>
            }
          />
        ) : (
          <div className="account-grid">
            {accounts.map((account) => {
              const bal = balances[account.id];
              return (
                <BalanceCard
                  key={account.id}
                  title={account.accountNumber}
                  value={bal ? formatMinorUnits(bal.balanceMinor, bal.currency) : '—'}
                  subtitle={`Currency: ${account.currency} • Opened ${new Date(account.createdAt).toLocaleDateString()}`}
                  status={account.status}
                  footer={
                    <div className="action-row">
                      <Link to={`/accounts/${account.id}`} className="button-link btn-sm">
                        Details
                      </Link>
                      <Link to={`/statements?accountId=${account.id}`} className="button-secondary btn-sm">
                        Statement
                      </Link>
                    </div>
                  }
                />
              );
            })}
          </div>
        )}
      </section>

      <section className="card">
        <div className="kpi-top" style={{ marginBottom: '0.75rem' }}>
          <div>
            <h2>Recent Transactions</h2>
            <p className="subtitle">Most recent activity across your accounts.</p>
          </div>
          <Link to="/transactions" className="button-secondary btn-sm">
            View Full History
          </Link>
        </div>
        <TransactionTable transactions={recentTransactions} />
      </section>

      <section className="card">
        <h2>Verify Account Inclusion in Merkle Sum Tree</h2>
        <p className="subtitle" style={{ marginBottom: '0.9rem' }}>
          Generate and cryptographically verify your Poseidon Merkle inclusion proof for any published snapshot
          without exposing any other customer balance.
        </p>

        {accounts.length === 0 || publishedProofs.length === 0 ? (
          <p className="helper-text">Requires at least one account and one published solvency proof.</p>
        ) : (
          <div className="form-stack">
            <div className="form-grid">
              <label className="field">
                <span>Account</span>
                <select value={selectedAccountId} onChange={(e) => setSelectedAccountId(e.target.value)}>
                  {accounts.map((acc) => (
                    <option key={acc.id} value={acc.id}>
                      {acc.accountNumber} ({acc.currency})
                    </option>
                  ))}
                </select>
              </label>

              <label className="field">
                <span>Published Snapshot</span>
                <select value={selectedSnapshotId} onChange={(e) => setSelectedSnapshotId(e.target.value)}>
                  {publishedProofs.map((p) => (
                    <option key={p.id} value={p.snapshotId}>
                      {p.snapshotId.slice(0, 8)}... • {new Date(p.generatedAt).toLocaleDateString()}
                    </option>
                  ))}
                </select>
              </label>
            </div>

            <div>
              <button
                type="button"
                className="btn-primary"
                onClick={handleVerifyInclusion}
                disabled={verifyingInclusion}
              >
                {verifyingInclusion ? 'Verifying...' : 'Generate & Verify Inclusion Proof'}
              </button>
            </div>

            {inclusionError && <AlertBanner tone="danger">{inclusionError}</AlertBanner>}

            {inclusionProof && inclusionVerification && (
              <div className="status-panel">
                <dl className="status-grid">
                  <dt>Inclusion Verification</dt>
                  <dd>
                    <StatusBadge
                      status={inclusionVerification.valid ? 'VALID' : 'FAILED'}
                      label={inclusionVerification.valid ? 'VALID MERKLE PATH' : 'INVALID'}
                    />
                  </dd>
                  <dt>Balance At Snapshot</dt>
                  <dd className="num">
                    <strong>{formatMinorUnits(inclusionProof.balanceMinor, 'INR')}</strong>
                  </dd>
                  <dt>Merkle Root</dt>
                  <dd className="mono">{inclusionProof.rootHash}</dd>
                  <dt>Leaf Hash</dt>
                  <dd className="mono">{inclusionProof.leafHash}</dd>
                </dl>
              </div>
            )}
          </div>
        )}
      </section>
    </div>
  );
}
