import { useEffect, useState } from 'react';
import { Link, useParams } from 'react-router-dom';
import { extractApiErrorMessage, fetchAccountById, fetchAccountTransactions } from '../api/client';
import { TransactionTable } from '../components/TransactionTable';
import type { AccountResponse, TransactionResponse } from '../types/api';

export function AccountDetailsPage() {
  const { accountId } = useParams<{ accountId: string }>();
  const [account, setAccount] = useState<AccountResponse | null>(null);
  const [transactions, setTransactions] = useState<TransactionResponse[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    if (!accountId) {
      setError('Account ID is missing');
      setLoading(false);
      return;
    }

    let active = true;
    Promise.all([fetchAccountById(accountId), fetchAccountTransactions(accountId)])
      .then(([accData, txData]) => {
        if (active) {
          setAccount(accData);
          setTransactions(txData);
          setError(null);
        }
      })
      .catch((err) => {
        if (active) {
          setError(extractApiErrorMessage(err, 'Unable to load account details'));
        }
      })
      .finally(() => {
        if (active) {
          setLoading(false);
        }
      });

    return () => {
      active = false;
    };
  }, [accountId]);

  return (
    <section className="card">
      <div className="section-header">
        <h1>Account Details</h1>
        <Link to="/dashboard" className="button-secondary">
          Back to Dashboard
        </Link>
      </div>

      {loading && <p>Loading account details...</p>}
      {!loading && error && <p className="status-error">{error}</p>}
      {!loading && account && (
        <>
          <div className="status-panel">
            <dl className="status-grid wide-grid">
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
              <dd className="badge-up">{account.status}</dd>
              <dt>Liability Ledger ID</dt>
              <dd className="mono">{account.ledgerAccountId ?? 'Pending'}</dd>
              <dt>Created At</dt>
              <dd>{new Date(account.createdAt).toLocaleString()}</dd>
            </dl>
          </div>

          <div className="status-panel">
            <h2>Account Transactions</h2>
            <TransactionTable transactions={transactions} />
          </div>
        </>
      )}
    </section>
  );
}
