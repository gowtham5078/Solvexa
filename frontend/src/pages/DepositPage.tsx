import { useEffect, useState, type FormEvent } from 'react';
import { Link } from 'react-router-dom';
import { depositFunds, extractApiErrorMessage, fetchMyAccounts } from '../api/client';
import type { AccountResponse, TransactionResponse } from '../types/api';
import { createIdempotencyKey, formatMinorUnits, parseMajorToMinorUnits } from '../utils/currency';

export function DepositPage() {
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
      setError('Please select a target account.');
      return;
    }

    setSubmitting(true);
    try {
      const tx = await depositFunds(
        { accountId: selected.id, amountMinor, currency: selected.currency },
        idempotencyKey,
      );
      setReceipt(tx);
      setAmountInput('');
      setIdempotencyKey(createIdempotencyKey());
    } catch (err) {
      setError(extractApiErrorMessage(err, 'Deposit failed'));
    } finally {
      setSubmitting(false);
    }
  };

  return (
    <section className="card form-card">
      <h1>Deposit Funds</h1>
      <p className="subtitle">Credit funds into an active VeriLedger account (stored in paise).</p>

      {accounts.length === 0 ? (
        <p className="subtitle">
          Open an account from your <Link to="/dashboard">Dashboard</Link> before depositing.
        </p>
      ) : (
        <form className="form-stack" onSubmit={handleSubmit}>
          <label className="field">
            <span>Target Account</span>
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
              placeholder="e.g. 5000.00"
              required
            />
          </label>

          <div className="field">
            <span>Idempotency Key</span>
            <input type="text" value={idempotencyKey} readOnly className="mono" />
          </div>

          {error && <p className="status-error">{error}</p>}

          <button type="submit" className="btn-primary" disabled={submitting}>
            {submitting ? 'Processing Deposit...' : 'Deposit Funds'}
          </button>
        </form>
      )}

      {receipt && (
        <div className="status-panel">
          <h2>Deposit Receipt</h2>
          <p>
            Deposited <strong>{formatMinorUnits(receipt.amountMinor, receipt.currency)}</strong> to{' '}
            <span className="mono">{receipt.destinationAccountNumber}</span>.
          </p>
          <Link to="/transactions">View Transaction History</Link>
        </div>
      )}
    </section>
  );
}
