import { useEffect, useState } from 'react';
import { Link, useParams } from 'react-router-dom';
import {
  extractApiErrorMessage,
  fetchAccountBalance,
  fetchAccountById,
  fetchAccountTransactions,
  fetchTransactionEntries,
} from '../api/client';
import { AlertBanner } from '../components/AlertBanner';
import { BalanceCard } from '../components/BalanceCard';
import { LoadingSkeleton } from '../components/LoadingSkeleton';
import { Modal } from '../components/Modal';
import { StatusBadge } from '../components/StatusBadge';
import { TransactionTable } from '../components/TransactionTable';
import type {
  AccountBalanceResponse,
  AccountResponse,
  LedgerEntryResponse,
  TransactionResponse,
} from '../types/api';
import { formatMinorUnits } from '../utils/currency';

export function AccountDetailsPage() {
  const { accountId } = useParams<{ accountId: string }>();
  const [account, setAccount] = useState<AccountResponse | null>(null);
  const [balance, setBalance] = useState<AccountBalanceResponse | null>(null);
  const [transactions, setTransactions] = useState<TransactionResponse[]>([]);
  const [selectedTx, setSelectedTx] = useState<TransactionResponse | null>(null);
  const [txEntries, setTxEntries] = useState<LedgerEntryResponse[]>([]);
  const [entriesLoading, setEntriesLoading] = useState(false);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    if (!accountId) {
      setError('Account ID is missing');
      setLoading(false);
      return;
    }

    let active = true;
    Promise.all([
      fetchAccountById(accountId),
      fetchAccountBalance(accountId),
      fetchAccountTransactions(accountId),
    ])
      .then(([accData, balData, txData]) => {
        if (!active) return;
        setAccount(accData);
        setBalance(balData);
        setTransactions(txData);
        setError(null);
      })
      .catch((err) => {
        if (active) setError(extractApiErrorMessage(err, 'Unable to load account details'));
      })
      .finally(() => {
        if (active) setLoading(false);
      });

    return () => {
      active = false;
    };
  }, [accountId]);

  const inspectTransaction = async (tx: TransactionResponse) => {
    setSelectedTx(tx);
    setEntriesLoading(true);
    setTxEntries([]);
    try {
      const entries = await fetchTransactionEntries(tx.id);
      setTxEntries(entries);
    } catch {
      setTxEntries([]);
    } finally {
      setEntriesLoading(false);
    }
  };

  return (
    <div className="page-stack">
      <section className="page-header">
        <div>
          <h1>Account Details {account ? `— ${account.accountNumber}` : ''}</h1>
          <p className="subtitle">Double-entry derived balance, metadata, and journal activity.</p>
        </div>
        <div className="action-row">
          {account && (
            <Link to={`/statements?accountId=${account.id}`} className="button-link">
              View Account Statement
            </Link>
          )}
          <Link to="/dashboard" className="button-secondary">
            Back to Dashboard
          </Link>
        </div>
      </section>

      {loading && <LoadingSkeleton rows={4} />}
      {!loading && error && <AlertBanner tone="danger">{error}</AlertBanner>}

      {!loading && account && (
        <>
          <section className="kpi-grid">
            <BalanceCard
              title="Ledger-Derived Balance"
              value={balance ? formatMinorUnits(balance.balanceMinor, balance.currency) : '—'}
              status={account.status}
              subtitle={`Liability ledger balance for ${account.accountNumber}`}
            />
            <BalanceCard
              title="Total Credits"
              value={balance ? formatMinorUnits(balance.totalCreditsMinor, balance.currency) : '—'}
              subtitle="Cumulative customer account credits"
            />
            <BalanceCard
              title="Total Debits"
              value={balance ? formatMinorUnits(balance.totalDebitsMinor, balance.currency) : '—'}
              subtitle="Cumulative customer account debits"
            />
          </section>

          <section className="card">
            <h2>Account Record</h2>
            <dl className="status-grid" style={{ marginTop: '0.75rem' }}>
              <dt>Account Number</dt>
              <dd className="mono">{account.accountNumber}</dd>
              <dt>Account ID</dt>
              <dd className="mono">{account.id}</dd>
              <dt>Owner</dt>
              <dd>
                {account.ownerName} ({account.ownerEmail})
              </dd>
              <dt>Currency</dt>
              <dd>{account.currency}</dd>
              <dt>Status</dt>
              <dd>
                <StatusBadge status={account.status} />
              </dd>
              <dt>Liability Ledger ID</dt>
              <dd className="mono">{account.ledgerAccountId ?? 'Pending'}</dd>
              <dt>Opened On</dt>
              <dd>{new Date(account.createdAt).toLocaleString()}</dd>
            </dl>
          </section>

          <section className="card">
            <h2>Account Transactions</h2>
            <p className="subtitle" style={{ marginBottom: '0.75rem' }}>
              Click any transaction row to inspect its balanced double-entry journal postings.
            </p>
            <TransactionTable transactions={transactions} onSelectTransaction={inspectTransaction} />
          </section>
        </>
      )}

      <Modal
        open={Boolean(selectedTx)}
        title={selectedTx ? `Journal Entries — ${selectedTx.transactionType}` : 'Journal Entries'}
        onClose={() => setSelectedTx(null)}
      >
        {selectedTx && (
          <div className="form-stack">
            <dl className="status-grid">
              <dt>Transaction ID</dt>
              <dd className="mono">{selectedTx.id}</dd>
              <dt>Amount</dt>
              <dd className="num">{formatMinorUnits(selectedTx.amountMinor, selectedTx.currency)}</dd>
              <dt>Status</dt>
              <dd>
                <StatusBadge status={selectedTx.status} />
              </dd>
            </dl>
            {entriesLoading ? (
              <LoadingSkeleton rows={2} />
            ) : (
              <div className="table-wrap">
                <table className="data-table">
                  <thead>
                    <tr>
                      <th>Side</th>
                      <th>Ledger Account</th>
                      <th className="num">Amount</th>
                      <th>Posted At</th>
                    </tr>
                  </thead>
                  <tbody>
                    {txEntries.map((entry) => (
                      <tr key={entry.id}>
                        <td>
                          <StatusBadge
                            status={entry.entrySide === 'CREDIT' ? 'COMPLETED' : 'PENDING'}
                            label={entry.entrySide}
                          />
                        </td>
                        <td>
                          <div>{entry.ledgerAccountName}</div>
                          <div className="mono">{entry.ledgerAccountId.slice(0, 14)}...</div>
                        </td>
                        <td className="num">{formatMinorUnits(entry.amountMinor, selectedTx.currency)}</td>
                        <td>{new Date(entry.postedAt || entry.createdAt).toLocaleString()}</td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            )}
          </div>
        )}
      </Modal>
    </div>
  );
}
