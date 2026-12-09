import { useCallback, useEffect, useState } from 'react';
import { extractApiErrorMessage, fetchAdminSystemHealth } from '../../api/client';
import { AlertBanner } from '../../components/AlertBanner';
import { BalanceCard } from '../../components/BalanceCard';
import { LoadingSkeleton } from '../../components/LoadingSkeleton';
import { StatusBadge } from '../../components/StatusBadge';
import type { SystemHealthResponse } from '../../types/api';

export function AdminHealthPanel() {
  const [health, setHealth] = useState<SystemHealthResponse | null>(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);

  const load = useCallback(async () => {
    setLoading(true);
    try {
      setHealth(await fetchAdminSystemHealth());
      setError(null);
    } catch (err) {
      setError(extractApiErrorMessage(err, 'Unable to load system health telemetry'));
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    load();
  }, [load]);

  if (loading && !health) {
    return <LoadingSkeleton rows={4} />;
  }

  return (
    <div className="page-stack">
      {error && <AlertBanner tone="danger">{error}</AlertBanner>}
      {health && (
        <>
          <section className="card">
            <div className="kpi-top">
              <div>
                <h2>Platform Infrastructure & Pipeline Telemetry</h2>
                <p className="subtitle">
                  Checked at {new Date(health.checkedAt).toLocaleString()} (Database, Redis, Kafka Outbox, ZK Prover)
                </p>
              </div>
              <button type="button" className="btn-secondary" onClick={load}>
                Refresh Telemetry
              </button>
            </div>
          </section>

          <section className="kpi-grid">
            <BalanceCard
              title="Overall Status"
              value={health.applicationStatus}
              status={health.applicationStatus}
              subtitle="Backend core & backing stores"
            />
            <BalanceCard
              title="PostgreSQL Primary"
              value={health.databaseStatus}
              status={health.databaseStatus}
              subtitle="Double-entry ACID system of record"
            />
            <BalanceCard
              title="Redis Cache & Tokens"
              value={health.redisStatus}
              status={health.redisStatus}
              subtitle="Ephemeral cache, revocation & rate limiting"
            />
            <BalanceCard
              title="Audit Hash Chain"
              value={health.auditChainValid ? 'VERIFIED' : 'INVALID'}
              status={health.auditChainValid ? 'VERIFIED' : 'MISMATCH'}
              subtitle={`${health.auditCheckedEvents} events validated`}
            />
          </section>

          <div className="grid-2">
            <section className="card">
              <h2>Transactional Outbox & Kafka Consumers</h2>
              <dl className="status-grid" style={{ marginTop: '0.75rem' }}>
                <dt>Kafka Event Bus</dt>
                <dd>
                  <StatusBadge status={health.kafkaEnabled ? 'UP' : 'DISABLED'} label={health.kafkaEnabled ? 'ENABLED' : 'OFF'} />
                </dd>
                <dt>Outbox Pending</dt>
                <dd className="num">{health.outboxPendingCount}</dd>
                <dt>Outbox Published</dt>
                <dd className="num">{health.outboxPublishedCount}</dd>
                <dt>Outbox Failed</dt>
                <dd className="num">
                  <StatusBadge
                    status={health.outboxFailedCount > 0 ? 'FAILED' : 'COMPLETED'}
                    label={String(health.outboxFailedCount)}
                  />
                </dd>
                <dt>Consumer Failures</dt>
                <dd className="num">
                  <StatusBadge
                    status={health.consumerFailureCount > 0 ? 'FAILED' : 'COMPLETED'}
                    label={String(health.consumerFailureCount)}
                  />
                </dd>
              </dl>
            </section>

            <section className="card">
              <h2>Runtime Engine Metrics</h2>
              <dl className="status-grid" style={{ marginTop: '0.75rem' }}>
                <dt>Failed Transactions</dt>
                <dd className="num">{health.failedTransactionsCount}</dd>
                <dt>ZK Proofs Generated</dt>
                <dd className="num">{health.zkProofGenerationCount}</dd>
                <dt>ZK Mean Latency (ms)</dt>
                <dd className="num">{health.zkProofGenerationMeanMs.toFixed(1)} ms</dd>
                <dt>HTTP API Requests</dt>
                <dd className="num">{health.apiRequestCount}</dd>
              </dl>
            </section>
          </div>
        </>
      )}
    </div>
  );
}
