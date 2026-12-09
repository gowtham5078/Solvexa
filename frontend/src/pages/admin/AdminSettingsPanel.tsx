import { useEffect, useState } from 'react';
import { extractApiErrorMessage, fetchAdminSystemHealth } from '../../api/client';
import { AlertBanner } from '../../components/AlertBanner';
import { BalanceCard } from '../../components/BalanceCard';
import { LoadingSkeleton } from '../../components/LoadingSkeleton';
import type { SystemHealthResponse } from '../../types/api';

export function AdminSettingsPanel() {
  const [health, setHealth] = useState<SystemHealthResponse | null>(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    setLoading(true);
    fetchAdminSystemHealth()
      .then((sys) => {
        setHealth(sys);
        setError(null);
      })
      .catch((err) => setError(extractApiErrorMessage(err, 'Unable to inspect platform security settings')))
      .finally(() => setLoading(false));
  }, []);

  if (loading) {
    return <LoadingSkeleton rows={4} />;
  }

  return (
    <div className="page-stack">
      {error && <AlertBanner tone="danger">{error}</AlertBanner>}

      <section className="kpi-grid">
        <BalanceCard
          title="Key Custody Provider"
          value="Ed25519 SPKI"
          status={health?.databaseStatus === 'UP' ? 'ACTIVE' : 'PENDING'}
          subtitle="Development software verifier · HSM/KMS interface ready"
        />
        <BalanceCard
          title="WORM Anchor Store"
          value="LOCAL FILE WORM"
          status="ANCHORED"
          subtitle="CREATE_NEW file lock in dev; S3 Object Lock Terraform provisioned"
        />
        <BalanceCard
          title="Redis Control Plane"
          value={health?.redisStatus ?? 'UNKNOWN'}
          status={health?.redisStatus ?? 'UNKNOWN'}
          subtitle="Non-authoritative cache, fixed-window rate limiters, & proof job state"
        />
        <BalanceCard
          title="Kafka Event Spine"
          value={health?.kafkaEnabled ? 'ENABLED' : 'DISABLED'}
          status={health?.kafkaEnabled ? 'ENABLED' : 'DISABLED'}
          subtitle="Transactional outbox with worker leases & DLT recovery"
        />
      </section>

      <section className="card">
        <h2>Security &amp; Cryptographic Governance Policy</h2>
        <dl className="status-grid" style={{ marginTop: '0.85rem' }}>
          <dt>Authentication Enforcement</dt>
          <dd>Stateless HS256 JWT with per-user `token_version` revocation, JTI blocklist, &amp; `mustChangePassword` gate</dd>
          <dt>Role Isolation Model</dt>
          <dd>Strict server-side `@PreAuthorize` across `CUSTOMER`, `ADMIN`, and read-only `AUDITOR` roles</dd>
          <dt>Brute-Force Protection</dt>
          <dd>5 failed logins trigger 15-minute lockout + Redis distributed fixed-window IP &amp; user throttles</dd>
          <dt>Snapshot &amp; Ledger Guarantees</dt>
          <dd>PostgreSQL immutability triggers (`V4`, `V7`, `V9`, `V12`, `V14`, `V18`) + double-entry watermark lock</dd>
          <dt>ZK Circuit Registry</dt>
          <dd>Groth16 BN254 with SHA-256 verification key pinning (`SOLVENCY_MST_D4_V1`)</dd>
          <dt>Audit Hash Chain Verification</dt>
          <dd>
            {health?.auditChainValid ? `VALID (${health.auditCheckedEvents} events verified)` : 'Verification Required'}
          </dd>
        </dl>
      </section>
    </div>
  );
}
