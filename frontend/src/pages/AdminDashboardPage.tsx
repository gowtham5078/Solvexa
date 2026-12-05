import { useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import {
  extractApiErrorMessage,
  fetchAllAccountsAdmin,
  fetchAllTransactionsAdmin,
} from '../api/client';
import { TransactionTable } from '../components/TransactionTable';
import type { AccountResponse, TransactionResponse } from '../types/api';

export function AdminDashboardPage() {
  const [accounts, setAccounts] = useState<AccountResponse[]>([]);
  const [transactions, setTransactions] = useState<TransactionResponse[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    let active = true;
    Promise.all([fetchAllAccountsAdmin(), fetchAllTransactionsAdmin()])
      .then(([accountData, txData]) => {
        if (active) {
          setAccounts(accountData);
          setTransactions(txData);
          setError(null);
        }
      })
      .catch((err) => {
        if (active) {
          setError(extractApiErrorMessage(err, 'Unable to load admin operations data'));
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
  }, []);

  return (
    <section className="card">
      <h1>Admin Operations Dashboard</h1>
      <p className="subtitle">System-wide overview of customer accounts and financial transactions.</p>

      {loading && <p>Loading operations data...</p>}
      {!loading && error && <p className="status-error">{error}</p>}

      {!loading && !error && (
        <>
          <div className="status-panel">
            <h2>Customer Accounts ({accounts.length})</h2>
            {accounts.length === 0 ? (
              <p className="subtitle">No customer accounts found.</p>
            ) : (
              <div className="table-wrap">
                <table className="data-table">
                  <thead>
                    <tr>
                      <th>Account Number</th>
                      <th>Owner</th>
                      <th>Currency</th>
                      <th>Status</th>
                      <th>Created</th>
                      <th>Inspect</th>
                    </tr>
                  </thead>
                  <tbody>
                    {accounts.map((acc) => (
                      <tr key={acc.id}>
                        <td className="mono">{acc.accountNumber}</td>
                        <td>
                          {acc.ownerName}
                          <div className="table-sub">{acc.ownerEmail}</div>
                        </td>
                        <td>{acc.currency}</td>
                        <td>
                          <span className="badge-up">{acc.status}</span>
                        </td>
                        <td>{new Date(acc.createdAt).toLocaleDateString()}</td>
                        <td>
                          <Link to={`/accounts/${acc.id}`}>Details</Link>
                        </td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            )}
          </div>

          <div className="status-panel">
            <h2>Platform Transactions ({transactions.length})</h2>
            <TransactionTable transactions={transactions} />
          </div>
        </>
      )}
    </section>
  );
}
