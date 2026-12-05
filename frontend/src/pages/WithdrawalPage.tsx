import { useEffect, useState, type FormEvent } from 'react';
import { Link } from 'react-router-dom';
import { extractApiErrorMessage, fetchMyAccounts, withdrawFunds } from '../api/client';
import type { AccountResponse, TransactionResponse } from '../types/api';
import { createIdempotencyKey, formatMinorUnits, parseMajorToMinorUnits } from '../utils/currency';

export function WithdrawalPage() {
  const [accounts, setAccounts] = useState<AccountResponse[]>([]);
  const [accountId, setAccountId] = useState('');
  const [amountInput, setAmountInput] = useState('');
  const [idempotencyKey, setIdempotencyKey] = useState(() => createIdempotencyKey());
  const [submitting, setSubmitting] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [receipt, setReceipt] = useState<TransactionResponse | null>(null);

  useEffect(() => {
    fetchMyAccounts()
      .then((list) => {
        setAccounts(list);
        if (list.length > 0) {
          setAccountId(list[0].id);
        }
      })
      .catch((err) => setError(extractApiErrorMessage(err, 'Unable to load accounts')));
  }, []);

  const handleSubmit = async (e: FormEvent) => {
    e.preventDefault();
    setError(null);
    setReceipt(null);

    const amountMinor = parseMajorToMinorUnits(amountInput);
    if (!amountMinor) {
      setError('Enter a valid positive INR amount (up to 2 decimal places).');
      return;
    }

    const selected = accounts.find((a) => a.id === accountId);
    if (!selected) {
      setError('Please select a source account.');
      return;
    }

    setSubmitting(true);
    try {
      const tx = await withdrawFunds(
        { accountId: selected.id, amountMinor, currency: selected.currency },
        idempotencyKey,
      );
      setReceipt(tx);
      setAmountInput('');
      setIdempotencyKey(createIdempotencyKey());
    } catch (err) {
      setError(extractApiErrorMessage(err, 'Withdrawal failed'));
    } finally {
      setSubmitting(false);
    }
  };

  return (
    <section className="card form-card">
      <h1>Withdraw Funds</h1>
      <p className="subtitle">Withdraw available funds from an active VeriLedger account.</p>

      {accounts.length === 0 ? (
        <p className="subtitle">
          Open an account from your <Link to="/dashboard">Dashboard</Link> first.
        </p>
      ) : (
        <form className="form-stack" onSubmit={handleSubmit}>
          <label className="field">
            <span>Source Account</span>
            <select value={accountId} onChange={(e) => setAccountId(e.target.value)} required>
              {accounts.map((acc) => (
                <option key={acc.id} value={acc.id}>
                  {acc.accountNumber} ({acc.currency})
                </option>
              ))}
            </select>
          </label>

          <label className="field">
            <span>Amount (INR)</span>
            <input
              type="text"
              inputMode="decimal"
              value={amountInput}
              onChange={(e) => setAmountInput(e.target.value)}
              placeholder="e.g. 2000.00"
              required
            />
          </label>

          <div className="field">
            <span>Idempotency Key</span>
            <input type="text" value={idempotencyKey} readOnly className="mono" />
          </div>

          {error && <p className="status-error">{error}</p>}

          <button type="submit" className="btn-primary" disabled={submitting}>
            {submitting ? 'Processing Withdrawal...' : 'Withdraw Funds'}
          </button>
        </form>
      )}

      {receipt && (
        <div className="status-panel">
          <h2>Withdrawal Receipt</h2>
          <p>
            Withdrew <strong>{formatMinorUnits(receipt.amountMinor, receipt.currency)}</strong> from{' '}
            <span className="mono">{receipt.sourceAccountNumber}</span>.
          </p>
          <Link to="/transactions">View Transaction History</Link>
        </div>
      )}
    </section>
  );
}
