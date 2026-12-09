import { useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import { fetchHealthStatus } from '../api/client';
import { StatusBadge } from '../components/StatusBadge';
import { useAuth } from '../context/AuthContext';
import type { HealthStatus } from '../types/api';

function roleHomeRoute(role: 'CUSTOMER' | 'ADMIN' | 'AUDITOR'): { path: string; label: string } {
  if (role === 'ADMIN') {
    return { path: '/admin', label: 'Open Admin Console' };
  }
  if (role === 'AUDITOR') {
    return { path: '/auditor', label: 'Open Auditor Workspace' };
  }
  return { path: '/dashboard', label: 'Open Customer Portal' };
}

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

  const target = user ? roleHomeRoute(user.role) : null;

  return (
    <div className="page-stack">
      <section className="page-header">
        <div style={{ maxWidth: 740 }}>
          <h1>Solvexa — Cryptographic Solvency & Ledger Platform</h1>
          <p className="subtitle">
            Enterprise-grade custody assurance combining immutable PostgreSQL double-entry accounting,
            Poseidon Merkle Sum Trees, Ed25519 bank reserve attestations, and Groth16 zero-knowledge proofs
            with Redis performance caching and Kafka event durability.
          </p>
        </div>
        <div className="action-row">
          {user && target ? (
            <>
              <Link to={target.path} className="button-link">
                {target.label}
              </Link>
              <Link to="/verify" className="button-secondary">
                ZK Proof Verifier
              </Link>
            </>
          ) : (
            <>
              <Link to="/login" className="button-link">
                Sign In
              </Link>
              <Link to="/register" className="button-secondary">
                Open Customer Account
              </Link>
              <Link to="/verify" className="button-secondary">
                Verify Public Proof
              </Link>
            </>
          )}
        </div>
      </section>

      <div className="grid-2">
        <section className="card">
          <h2>Four Cryptographic Assurance Pillars</h2>
          <dl className="status-grid" style={{ marginTop: '0.75rem' }}>
            <dt>Double-Entry Core</dt>
            <dd>Balanced debit/credit postings with database immutability triggers and idempotency.</dd>
            <dt>Poseidon Merkle Sum</dt>
            <dd>Aggregates liabilities bottom-up without leaking individual customer balances to auditors.</dd>
            <dt>Ed25519 Attestations</dt>
            <dd>External custodian banks cryptographically sign off-chain asset reserves per snapshot.</dd>
            <dt>Groth16 Solvency ZK</dt>
            <dd>Mathematically proves Assets ≥ Liabilities against the committed Merkle liability root.</dd>
          </dl>
        </section>

        <section className="card">
          <h2>Live Platform Connectivity</h2>
          {loading && <p className="subtitle">Checking backend service health...</p>}
          {!loading && health && (
            <dl className="status-grid" style={{ marginTop: '0.75rem' }}>
              <dt>Core Service</dt>
              <dd className="mono">{health.service}</dd>
              <dt>API Status</dt>
              <dd>
                <StatusBadge status={health.status} />
              </dd>
              <dt>Redis Layer</dt>
              <dd>
                <StatusBadge status={health.redis ?? 'UP'} />
              </dd>
              <dt>Engine Release</dt>
              <dd>Milestone {health.milestone} + Security Overhaul</dd>
            </dl>
          )}
          {!loading && error && <p className="status-error">{error}</p>}
        </section>
      </div>
    </div>
  );
}
