import { useCallback, useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import { createAccount, extractApiErrorMessage, fetchMyAccounts } from '../api/client';
import { useAuth } from '../context/AuthContext';
import type { AccountResponse } from '../types/api';

export function CustomerDashboardPage() {
  const { user } = useAuth();
  const [accounts, setAccounts] = useState<AccountResponse[]>([]);
  const [loading, setLoading] = useState(true);
  const [creating, setCreating] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const loadAccounts = useCallback(async () => {
    setLoading(true);
    try {
      const data = await fetchMyAccounts();
      setAccounts(data);
      setError(null);
    } catch (err) {
      setError(extractApiErrorMessage(err, 'Unable to load accounts'));
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    loadAccounts();
  }, [loadAccounts]);

  const handleCreateAccount = async () => {
    setCreating(true);
    setError(null);
    try {
      await createAccount('INR');
      await loadAccounts();
    } catch (err) {
      setError(extractApiErrorMessage(err, 'Unable to create account'));
    } finally {
      setCreating(false);
    }
  };

  return (
    <section className="card">
      <div className="section-header">
        <div>
          <h1>Customer Dashboard</h1>
          <p className="subtitle">
            Welcome, {user?.name} ({user?.email})
          </p>
        </div>
        <button type="button" className="btn-primary" onClick={handleCreateAccount} disabled={creating}>
          {creating ? 'Opening...' : '+ Open INR Account'}
        </button>
      </div>

      <div className="action-row">
        <Link to="/deposit" className="button-secondary">
          Deposit Funds
        </Link>
        <Link to="/withdraw" className="button-secondary">
          Withdraw Funds
        </Link>
        <Link to="/transfer" className="button-secondary">
          Transfer Funds
        </Link>
        <Link to="/transactions" className="button-secondary">
          Transaction History
        </Link>
      </div>

      {error && <p className="status-error">{error}</p>}

      {loading ? (
        <p>Loading accounts...</p>
      ) : accounts.length === 0 ? (
        <div className="empty-state">
          <p>You do not have any financial accounts yet.</p>
          <p className="subtitle">Click "Open INR Account" to create your first ledger-backed account.</p>
        </div>
      ) : (
        <div className="account-grid">
          {accounts.map((account) => (
            <div key={account.id} className="account-card">
              <div className="account-card-top">
                <span className="account-number">{account.accountNumber}</span>
                <span className="badge-up">{account.status}</span>
              </div>
              <p className="account-meta">Currency: {account.currency}</p>
              <p className="account-meta">
                Opened: {new Date(account.createdAt).toLocaleDateString()}
              </p>
              <Link to={`/accounts/${account.id}`} className="button-link">
                View Details
              </Link>
            </div>
          ))}
        </div>
      )}
    </section>
  );
}
