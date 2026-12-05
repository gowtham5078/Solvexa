import { useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import { fetchHealthStatus } from '../api/client';
import { useAuth } from '../context/AuthContext';
import type { HealthStatus } from '../types/api';

export function HomePage() {
  const { user } = useAuth();
  const [health, setHealth] = useState<HealthStatus | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [loading, setLoading] = useState<boolean>(true);

  useEffect(() => {
    let active = true;

    fetchHealthStatus()
      .then((res) => {
        if (active) {
          setHealth(res.data);
          setError(null);
        }
      })
      .catch(() => {
        if (active) {
          setError('Backend API is currently unreachable.');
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
      <h1>VeriLedger Platform</h1>
      <p className="subtitle">
        Privacy-preserving financial solvency verification platform built on double-entry accounting.
      </p>

      <div className="action-row">
        {user ? (
          <Link to={user.role === 'ADMIN' ? '/admin' : '/dashboard'} className="button-link">
            Go to {user.role === 'ADMIN' ? 'Admin Console' : 'Customer Dashboard'}
          </Link>
        ) : (
          <>
            <Link to="/login" className="button-link">
              Sign In
            </Link>
            <Link to="/register" className="button-secondary">
              Create Customer Account
            </Link>
          </>
        )}
      </div>

      <div className="status-panel">
        <h2>Backend Connectivity</h2>
        {loading && <p>Checking backend status...</p>}
        {!loading && health && (
          <dl className="status-grid">
            <dt>Service</dt>
            <dd>{health.service}</dd>
            <dt>Status</dt>
            <dd className="badge-up">{health.status}</dd>
            <dt>Milestone</dt>
            <dd>{health.milestone}</dd>
          </dl>
        )}
        {!loading && error && <p className="status-error">{error}</p>}
      </div>
    </section>
  );
}
