import { useEffect, useState, type FormEvent } from 'react';
import { Link } from 'react-router-dom';
import {
  extractApiErrorMessage,
  fetchAccountBalance,
  fetchMyAccounts,
  transferFunds,
} from '../api/client';
import { AlertBanner } from '../components/AlertBanner';
import { LoadingSkeleton } from '../components/LoadingSkeleton';
import { StatusBadge } from '../components/StatusBadge';
import { useToast } from '../context/ToastContext';
import type { AccountBalanceResponse, AccountResponse, TransactionResponse } from '../types/api';
import { createIdempotencyKey, formatMinorUnits, parseMajorToMinorUnits } from '../utils/currency';

export function TransferPage() {
  const { showToast } = useToast();
  const [accounts, setAccounts] = useState<AccountResponse[]>([]);
  const [balances, setBalances] = useState<Record<string, AccountBalanceResponse>>({});
  const [sourceAccountId, setSourceAccountId] = useState('');
  const [destinationAccountNumber, setDestinationAccountNumber] = useState('');
  const [amountInput, setAmountInput] = useState('');
  const [idempotencyKey, setIdempotencyKey] = useState(() => createIdempotencyKey());
  const [loadingAccounts, setLoadingAccounts] = useState(true);
  const [submitting, setSubmitting] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [receipt, setReceipt] = useState<TransactionResponse | null>(null);

  const loadAccountsAndBalances = async () => {
    try {
      const list = await fetchMyAccounts();
      const activeAccounts = list.filter((a) => a.status === 'ACTIVE');
      setAccounts(activeAccounts);
      if (activeAccounts.length > 0 && !sourceAccountId) {
        setSourceAccountId(activeAccounts[0].id);
      }
      const entries = await Promise.all(
        activeAccounts.map(async (acc) => {
          try {
            return [acc.id, await fetchAccountBalance(acc.id)] as const;
          } catch {
            return null;
          }
        }),
      );
      const next: Record<string, AccountBalanceResponse> = {};
      for (const item of entries) {
        if (item) next[item[0]] = item[1];
      }
      setBalances(next);
    } finally {
      setLoadingAccounts(false);
    }
  };

  useEffect(() => {
    loadAccountsAndBalances().catch((err) =>
      setError(extractApiErrorMessage(err, 'Unable to load accounts')),
    );
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  const selectedBalance = sourceAccountId ? balances[sourceAccountId]?.balanceMinor ?? null : null;
  const parsedMinor = parseMajorToMinorUnits(amountInput);

  const handleSubmit = async (e: FormEvent) => {
    e.preventDefault();
    setError(null);
    setReceipt(null);

    if (!parsedMinor) {
      setError('Enter a valid positive INR amount (up to 2 decimal places).');
      return;
    }

    const selected = accounts.find((a) => a.id === sourceAccountId);
    if (!selected) {
      setError('Please select an active source account.');
      return;
    }

    setSubmitting(true);
    try {
      const tx = await transferFunds(
        {
          sourceAccountId: selected.id,
          destinationAccountNumber: destinationAccountNumber.trim().toUpperCase(),
          amountMinor: parsedMinor,
          currency: selected.currency,
        },
        idempotencyKey,
      );
      setReceipt(tx);
      setAmountInput('');
      setDestinationAccountNumber('');
      setIdempotencyKey(createIdempotencyKey());
      showToast(`Transferred ${formatMinorUnits(tx.amountMinor, tx.currency)}`, 'success');
      await loadAccountsAndBalances();
    } catch (err) {
      setError(extractApiErrorMessage(err, 'Transfer failed'));
    } finally {
      setSubmitting(false);
    }
  };

  return (
    <section className="card form-card">
      <h1>Internal Transfer</h1>
      <p className="subtitle" style={{ marginBottom: '1rem' }}>
        Execute atomic, deadlock-safe double-entry transfers between active Solvexa accounts.
      </p>

      {loadingAccounts ? (
        <LoadingSkeleton rows={3} />
      ) : accounts.length === 0 ? (
        <AlertBanner tone="warn">
          No active account found. Open an account from your <Link to="/dashboard">Customer Portal</Link>.
        </AlertBanner>
      ) : (
        <form className="form-stack" onSubmit={handleSubmit}>
          <label className="field">
            <span>Source Active Account</span>
            <select value={sourceAccountId} onChange={(e) => setSourceAccountId(e.target.value)} required>
              {accounts.map((acc) => (
                <option key={acc.id} value={acc.id}>
                  {acc.accountNumber} ({acc.currency}) — Bal:{' '}
                  {balances[acc.id] ? formatMinorUnits(balances[acc.id].balanceMinor, acc.currency) : '...'}
                </option>
              ))}
            </select>
          </label>

          {selectedBalance !== null && (
            <div className="status-panel" style={{ marginTop: 0 }}>
              <div className="kpi-top">
                <span className="subtitle">Available Balance</span>
                <strong className="num">{formatMinorUnits(selectedBalance, 'INR')}</strong>
              </div>
              {parsedMinor && (
                <div className="kpi-top" style={{ marginTop: 4 }}>
                  <span className="subtitle">Projected Balance After Transfer</span>
                  <strong
                    className="num"
                    style={{ color: selectedBalance - parsedMinor < 0 ? '#b91c1c' : '#0f172a' }}
                  >
                    {formatMinorUnits(selectedBalance - parsedMinor, 'INR')}
                  </strong>
                </div>
              )}
            </div>
          )}

          <label className="field">
            <span>Destination Account Number</span>
            <input
              type="text"
              value={destinationAccountNumber}
              onChange={(e) => setDestinationAccountNumber(e.target.value)}
              placeholder="e.g. VL123456789012"
              className="mono"
              required
            />
          </label>

          <label className="field">
            <span>Amount (INR)</span>
            <input
              type="text"
              inputMode="decimal"
              value={amountInput}
              onChange={(e) => setAmountInput(e.target.value)}
              placeholder="e.g. 1250.50"
              required
            />
          </label>

          <label className="field">
            <span>Idempotency Key (Preserved Across Retries)</span>
            <input type="text" value={idempotencyKey} readOnly className="mono" />
          </label>

          {error && <AlertBanner tone="danger">{error}</AlertBanner>}

          <button type="submit" className="btn-primary" disabled={submitting}>
            {submitting ? 'Submitting Transfer...' : 'Confirm Transfer'}
          </button>
        </form>
      )}

      {receipt && (
        <div className="status-panel">
          <div className="kpi-top" style={{ marginBottom: '0.5rem' }}>
            <strong>Transfer Settled</strong>
            <StatusBadge status={receipt.status} />
          </div>
          <dl className="status-grid">
            <dt>Transaction ID</dt>
            <dd className="mono">{receipt.id}</dd>
            <dt>Destination</dt>
            <dd className="mono">{receipt.destinationAccountNumber ?? '—'}</dd>
            <dt>Amount</dt>
            <dd className="num">{formatMinorUnits(receipt.amountMinor, receipt.currency)}</dd>
          </dl>
        </div>
      )}
    </section>
  );
}
