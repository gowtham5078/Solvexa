import { useCallback, useEffect, useMemo, useState } from 'react';
import { useSearchParams } from 'react-router-dom';
import { extractApiErrorMessage, fetchAccountStatement, fetchMyAccounts } from '../api/client';
import { AlertBanner } from '../components/AlertBanner';
import { BalanceCard } from '../components/BalanceCard';
import { EmptyState } from '../components/EmptyState';
import { LoadingSkeleton } from '../components/LoadingSkeleton';
import { StatusBadge } from '../components/StatusBadge';
import type { AccountResponse, AccountStatementResponse } from '../types/api';
import { formatMinorUnits } from '../utils/currency';

function defaultFromDate(): string {
  const dt = new Date(Date.now() - 30 * 86400 * 1000);
  return dt.toISOString().slice(0, 10);
}

function defaultToDate(): string {
  return new Date().toISOString().slice(0, 10);
}

export function StatementsPage() {
  const [searchParams] = useSearchParams();
  const [accounts, setAccounts] = useState<AccountResponse[]>([]);
  const [accountId, setAccountId] = useState(searchParams.get('accountId') ?? '');
  const [from, setFrom] = useState(defaultFromDate);
  const [to, setTo] = useState(defaultToDate);
  const [statement, setStatement] = useState<AccountStatementResponse | null>(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    fetchMyAccounts()
      .then((list) => {
        setAccounts(list);
        if (!accountId && list.length > 0) {
          setAccountId(list[0].id);
        }
      })
      .catch((err) => setError(extractApiErrorMessage(err, 'Unable to load customer accounts')));
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  const loadStatement = useCallback(async () => {
    if (!accountId) {
      setLoading(false);
      return;
    }
    setLoading(true);
    try {
      const fromIso = from ? new Date(`${from}T00:00:00Z`).toISOString() : undefined;
      const toIso = to ? new Date(`${to}T23:59:59Z`).toISOString() : undefined;
      const data = await fetchAccountStatement(accountId, fromIso, toIso);
      setStatement(data);
      setError(null);
    } catch (err) {
      setError(extractApiErrorMessage(err, 'Unable to generate account statement'));
    } finally {
      setLoading(false);
    }
  }, [accountId, from, to]);

  useEffect(() => {
    loadStatement();
  }, [loadStatement]);

  const rowsWithRunning = useMemo(() => {
    if (!statement) return [];
    let running = statement.openingBalanceMinor;
    return statement.entries.map((entry) => {
      running = entry.entrySide === 'CREDIT' ? running + entry.amountMinor : running - entry.amountMinor;
      return { entry, runningBalanceMinor: running };
    });
  }, [statement]);

  const exportCsv = () => {
    if (!statement) return;
    const header = ['Date', 'Side', 'AmountMinor', 'RunningBalanceMinor', 'TransactionId'];
    const lines = [
      header.join(','),
      ...rowsWithRunning.map(({ entry, runningBalanceMinor }) =>
        [
          entry.postedAt || entry.createdAt,
          entry.entrySide,
          entry.amountMinor,
          runningBalanceMinor,
          entry.transactionId,
        ]
          .map((cell) => `"${String(cell).replace(/"/g, '""')}"`)
          .join(','),
      ),
    ];
    const blob = new Blob([lines.join('\n')], { type: 'text/csv;charset=utf-8' });
    const url = URL.createObjectURL(blob);
    const link = document.createElement('a');
    link.href = url;
    link.download = `statement-${statement.accountNumber}-${from}-to-${to}.csv`;
    link.click();
    URL.revokeObjectURL(url);
  };

  return (
    <div className="page-stack">
      <section className="page-header no-print">
        <div>
          <h1>Account Statements</h1>
          <p className="subtitle">
            Reconciled double-entry ledger statement with opening, closing, and running balances.
          </p>
        </div>
        <div className="action-row">
          <button type="button" className="btn-secondary" disabled={!statement} onClick={exportCsv}>
            Download CSV
          </button>
          <button type="button" className="btn-primary" disabled={!statement} onClick={() => window.print()}>
            Print Statement
          </button>
        </div>
      </section>

      <section className="card no-print">
        <div className="form-grid">
          <label className="field">
            <span>Custody Account</span>
            <select value={accountId} onChange={(e) => setAccountId(e.target.value)}>
              {accounts.map((acc) => (
                <option key={acc.id} value={acc.id}>
                  {acc.accountNumber} ({acc.currency} — {acc.status})
                </option>
              ))}
            </select>
          </label>
          <label className="field">
            <span>From Date</span>
            <input type="date" value={from} onChange={(e) => setFrom(e.target.value)} />
          </label>
          <label className="field">
            <span>To Date</span>
            <input type="date" value={to} onChange={(e) => setTo(e.target.value)} />
          </label>
        </div>
      </section>

      {error && <AlertBanner tone="danger">{error}</AlertBanner>}

      {loading ? (
        <LoadingSkeleton rows={4} />
      ) : error ? null : !statement ? (
        <EmptyState
          title="No account selected"
          description="Open an INR custody account from your dashboard to generate statements."
        />
      ) : (
        <>
          <section className="kpi-grid">
            <BalanceCard
              title="Opening Balance"
              value={formatMinorUnits(statement.openingBalanceMinor, statement.currency)}
              subtitle={`From ${new Date(statement.from ?? `${from}T00:00:00Z`).toLocaleDateString()}`}
            />
            <BalanceCard
              title="Period Credits"
              value={formatMinorUnits(statement.totalCreditsMinor, statement.currency)}
              subtitle="Settled account inflows"
            />
            <BalanceCard
              title="Period Debits"
              value={formatMinorUnits(statement.totalDebitsMinor, statement.currency)}
              subtitle="Settled account outflows"
            />
            <BalanceCard
              title="Closing Balance"
              value={formatMinorUnits(statement.closingBalanceMinor, statement.currency)}
              subtitle={`Account ${statement.accountNumber}`}
              status="ACTIVE"
            />
          </section>

          <section className="card">
            <h2>Statement Ledger Lines ({statement.entries.length})</h2>
            {statement.entries.length === 0 ? (
              <p className="helper-text">No ledger postings during the selected period.</p>
            ) : (
              <div className="table-wrap" style={{ marginTop: '0.75rem' }}>
                <table className="data-table">
                  <thead>
                    <tr>
                      <th>Posted At</th>
                      <th>Side</th>
                      <th>Ledger Account</th>
                      <th>Transaction Reference</th>
                      <th className="num">Amount</th>
                      <th className="num">Running Balance</th>
                    </tr>
                  </thead>
                  <tbody>
                    {rowsWithRunning.map(({ entry, runningBalanceMinor }) => (
                      <tr key={entry.id}>
                        <td>{new Date(entry.postedAt || entry.createdAt).toLocaleString()}</td>
                        <td>
                          <StatusBadge
                            status={entry.entrySide === 'CREDIT' ? 'COMPLETED' : 'PENDING'}
                            label={entry.entrySide}
                          />
                        </td>
                        <td>{entry.ledgerAccountName}</td>
                        <td className="mono">{entry.transactionId.slice(0, 12)}...</td>
                        <td className="num">{formatMinorUnits(entry.amountMinor, statement.currency)}</td>
                        <td className="num">
                          <strong>{formatMinorUnits(runningBalanceMinor, statement.currency)}</strong>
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
    </div>
  );
}
