import { useEffect, useState, type FormEvent } from 'react';
import { Link } from 'react-router-dom';
import { extractApiErrorMessage, fetchMyAccounts, transferFunds } from '../api/client';
import type { AccountResponse, TransactionResponse } from '../types/api';
import { createIdempotencyKey, formatMinorUnits, parseMajorToMinorUnits } from '../utils/currency';

export function TransferPage() {
  const [accounts, setAccounts] = useState<AccountResponse[]>([]);
  const [sourceAccountId, setSourceAccountId] = useState('');
  const [destinationAccountNumber, setDestinationAccountNumber] = useState('');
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
          setSourceAccountId(list[0].id);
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

    const selected = accounts.find((a) => a.id === sourceAccountId);
    if (!selected) {
      setError('Please select a source account.');
      return;
    }

    setSubmitting(true);
    try {
      const tx = await transferFunds(
        {
          sourceAccountId: selected.id,
          destinationAccountNumber: destinationAccountNumber.trim().toUpperCase(),
          amountMinor,
          currency: selected.currency,
        },
        idempotencyKey,
      );
      setReceipt(tx);
      setAmountInput('');
      setDestinationAccountNumber('');
      setIdempotencyKey(createIdempotencyKey());
    } catch (err) {
      setError(extractApiErrorMessage(err, 'Transfer failed'));
    } finally {
      setSubmitting(false);
    }
  };

  return (
    <section className="card form-card">
      <h1>Transfer Funds</h1>
      <p className="subtitle">Transfer INR atomically between two VeriLedger accounts.</p>

      {accounts.length === 0 ? (
        <p className="subtitle">
          Open an account from your <Link to="/dashboard">Dashboard</Link> first.
        </p>
      ) : (
        <form className="form-stack" onSubmit={handleSubmit}>
          <label className="field">
            <span>Source Account</span>
            <select value={sourceAccountId} onChange={(e) => setSourceAccountId(e.target.value)} required>
              {accounts.map((acc) => (
                <option key={acc.id} value={acc.id}>
                  {acc.accountNumber} ({acc.currency})
                </option>
              ))}
            </select>
          </label>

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
              placeholder="e.g. 1000.00"
              required
            />
          </label>

          <div className="field">
            <span>Idempotency Key</span>
            <input type="text" value={idempotencyKey} readOnly className="mono" />
          </div>

          {error && <p className="status-error">{error}</p>}

          <button type="submit" className="btn-primary" disabled={submitting}>
            {submitting ? 'Processing Transfer...' : 'Transfer Funds'}
          </button>
        </form>
      )}

      {receipt && (
        <div className="status-panel">
          <h2>Transfer Receipt</h2>
          <p>
            Transferred <strong>{formatMinorUnits(receipt.amountMinor, receipt.currency)}</strong> from{' '}
            <span className="mono">{receipt.sourceAccountNumber}</span> to{' '}
            <span className="mono">{receipt.destinationAccountNumber}</span>.
          </p>
          <Link to="/transactions">View Transaction History</Link>
        </div>
      )}
    </section>
  );
}
