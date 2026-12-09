interface StatusBadgeProps {
  status: string;
  label?: string;
}

const POSITIVE_STATES = new Set([
  'ACTIVE',
  'COMPLETED',
  'APPROVED',
  'ELIGIBLE_FOR_PROOF',
  'ACCEPTED',
  'VERIFIED',
  'VERIFIED_SOLVENT',
  'VALID',
  'TRUE',
  'UP',
  'ANCHORED',
  'PUBLISHED',
  'ENABLED',
]);

const WARN_STATES = new Set([
  'CREATED',
  'RECONCILED',
  'UNDER_EXTERNAL_REVIEW',
  'GENERATED',
  'ASSIGNED',
  'SUPERSEDED',
  'STALE_SNAPSHOT',
  'MISSING_ATTESTATION',
  'VERIFIED_NOT_SOLVENT',
  'PENDING',
  'QUEUED',
  'PROCESSING',
  'DEGRADED',
  'FROZEN',
]);

const DANGER_STATES = new Set([
  'REJECTED',
  'REVOKED',
  'COMPROMISED',
  'EXPIRED',
  'FAILED',
  'CLOSED',
  'INVALID_PROOF',
  'MISMATCH',
  'FALSE',
  'DISABLED',
  'LOCKED',
  'DOWN',
  'REVERSED',
]);

export function StatusBadge({ status, label }: StatusBadgeProps) {
  const normalized = status.toUpperCase();
  let toneClass = 'pill-neutral';
  if (POSITIVE_STATES.has(normalized)) {
    toneClass = 'pill-success';
  } else if (WARN_STATES.has(normalized)) {
    toneClass = 'pill-warn';
  } else if (DANGER_STATES.has(normalized)) {
    toneClass = 'pill-danger';
  }

  return <span className={`status-pill ${toneClass}`}>{label ?? status}</span>;
}
