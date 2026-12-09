import { useCallback, useEffect, useMemo, useState } from 'react';
import {
  anchorAuditCheckpoint,
  extractApiErrorMessage,
  fetchAuditCheckpoints,
  fetchAuditEventsPaged,
  verifyAuditChain,
} from '../../api/client';
import { AlertBanner } from '../../components/AlertBanner';
import { BalanceCard } from '../../components/BalanceCard';
import { DataTable, type ColumnDef } from '../../components/DataTable';
import { Modal } from '../../components/Modal';
import { StatusBadge } from '../../components/StatusBadge';
import { useToast } from '../../context/ToastContext';
import type { AuditChainVerificationResponse, AuditCheckpointResponse, PagedResponse } from '../../types/api';

interface AuditEventItem {
  id: string;
  sequenceNumber: number;
  actorId: string | null;
  action: string;
  entityType: string;
  entityId: string | null;
  eventPayload: string;
  occurredAt: string;
  correlationId: string;
  previousHash: string;
  eventHash: string;
}

export function AdminAuditPanel() {
  const { showToast } = useToast();
  const [chain, setChain] = useState<AuditChainVerificationResponse | null>(null);
  const [eventsPage, setEventsPage] = useState<PagedResponse<AuditEventItem> | null>(null);
  const [page, setPage] = useState(0);
  const [checkpoints, setCheckpoints] = useState<AuditCheckpointResponse[]>([]);
  const [search, setSearch] = useState('');
  const [selectedEvent, setSelectedEvent] = useState<AuditEventItem | null>(null);
  const [loading, setLoading] = useState(true);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const load = useCallback(async () => {
    setLoading(true);
    try {
      const [chainRes, eventsRes, cpRes] = await Promise.all([
        verifyAuditChain(),
        fetchAuditEventsPaged(page, 25),
        fetchAuditCheckpoints().catch(() => []),
      ]);
      setChain(chainRes);
      setEventsPage(eventsRes);
      setCheckpoints(cpRes);
      setError(null);
    } catch (err) {
      setError(extractApiErrorMessage(err, 'Unable to load audit trail'));
    } finally {
      setLoading(false);
    }
  }, [page]);

  useEffect(() => {
    load();
  }, [load]);

  const filteredEvents = useMemo(() => {
    const items = eventsPage?.content ?? [];
    const q = search.trim().toLowerCase();
    if (!q) return items;
    return items.filter(
      (ev) =>
        ev.action.toLowerCase().includes(q) ||
        ev.entityType.toLowerCase().includes(q) ||
        (ev.entityId ?? '').toLowerCase().includes(q) ||
        (ev.correlationId ?? '').toLowerCase().includes(q),
    );
  }, [eventsPage, search]);

  const handleAnchor = async () => {
    setBusy(true);
    try {
      const cp = await anchorAuditCheckpoint();
      showToast(`Anchored audit checkpoint #${cp.latestSequence}`, 'success');
      await load();
    } catch (err) {
      showToast(extractApiErrorMessage(err, 'Checkpoint anchoring failed'), 'danger');
    } finally {
      setBusy(false);
    }
  };

  const columns: ColumnDef<AuditEventItem>[] = [
    { key: 'seq', header: 'Seq', sortValue: (e) => e.sequenceNumber, render: (e) => <span className="mono">#{e.sequenceNumber}</span> },
    { key: 'action', header: 'Action', sortValue: (e) => e.action, render: (e) => <strong>{e.action}</strong> },
    { key: 'entity', header: 'Entity', sortValue: (e) => e.entityType, render: (e) => `${e.entityType} (${(e.entityId ?? '—').slice(0, 8)})` },
    { key: 'time', header: 'Timestamp', sortValue: (e) => e.occurredAt, render: (e) => new Date(e.occurredAt).toLocaleString() },
    { key: 'hash', header: 'Event Hash', render: (e) => <span className="mono">{e.eventHash.slice(0, 16)}...</span> },
  ];

  return (
    <div className="page-stack">
      {error && <AlertBanner tone="danger">{error}</AlertBanner>}

      <section className="kpi-grid">
        <BalanceCard
          title="Hash-Chain Integrity"
          value={chain?.valid ? 'VALID CHAIN' : 'CHECK REQUIRED'}
          status={chain?.valid ? 'VERIFIED' : 'MISMATCH'}
          subtitle={`Checked ${chain?.checkedEvents ?? 0} immutable audit log events`}
        />
        <BalanceCard
          title="External Audit Checkpoints"
          value={String(checkpoints.length)}
          subtitle={checkpoints[0] ? `Latest seq #${checkpoints[0].latestSequence}` : 'No checkpoints yet'}
          footer={
            <button type="button" className="btn-primary btn-sm" disabled={busy} onClick={handleAnchor}>
              {busy ? 'Anchoring...' : 'Anchor New Checkpoint'}
            </button>
          }
        />
      </section>

      <section className="card">
        <div className="kpi-top" style={{ marginBottom: '0.85rem' }}>
          <div>
            <h2>Cryptographic Audit Log</h2>
            <p className="subtitle">Append-only SHA-256 hash-linked audit records protected by PostgreSQL triggers.</p>
          </div>
          <input
            type="text"
            value={search}
            onChange={(e) => setSearch(e.target.value)}
            placeholder="Filter action or entity..."
            style={{ padding: '0.45rem 0.7rem', borderRadius: 6, border: '1px solid #cbd5e1' }}
          />
        </div>

        <DataTable
          rows={filteredEvents}
          columns={columns}
          rowKey={(e) => e.id}
          loading={loading}
          onRowClick={(e) => setSelectedEvent(e)}
          page={eventsPage?.page}
          totalPages={eventsPage?.totalPages}
          totalElements={eventsPage?.totalElements}
          onPageChange={setPage}
          emptyTitle="No audit events"
          emptyDescription="Audit records appear automatically as platform actions execute."
        />
      </section>

      <Modal
        open={Boolean(selectedEvent)}
        title={selectedEvent ? `Audit Event #${selectedEvent.sequenceNumber} — ${selectedEvent.action}` : 'Audit Event'}
        onClose={() => setSelectedEvent(null)}
      >
        {selectedEvent && (
          <dl className="status-grid">
            <dt>Event ID</dt>
            <dd className="mono">{selectedEvent.id}</dd>
            <dt>Actor ID</dt>
            <dd className="mono">{selectedEvent.actorId ?? 'SYSTEM'}</dd>
            <dt>Entity</dt>
            <dd>{selectedEvent.entityType} / {selectedEvent.entityId ?? '—'}</dd>
            <dt>Correlation ID</dt>
            <dd className="mono">{selectedEvent.correlationId}</dd>
            <dt>Occurred At</dt>
            <dd>{new Date(selectedEvent.occurredAt).toLocaleString()}</dd>
            <dt>Previous Hash</dt>
            <dd className="mono" style={{ wordBreak: 'break-all' }}>{selectedEvent.previousHash}</dd>
            <dt>Event Hash</dt>
            <dd className="mono" style={{ wordBreak: 'break-all' }}>{selectedEvent.eventHash}</dd>
            <dt>Canonical Payload</dt>
            <dd><pre className="mono" style={{ whiteSpace: 'pre-wrap', margin: 0 }}>{selectedEvent.eventPayload}</pre></dd>
          </dl>
        )}
      </Modal>

      <section className="card">
        <h2>Anchored Checkpoints History ({checkpoints.length})</h2>
        <div className="table-wrap" style={{ marginTop: '0.75rem' }}>
          <table className="data-table">
            <thead>
              <tr>
                <th>Seq #</th>
                <th>Chain Hash</th>
                <th>External Store Ref</th>
                <th>Anchored At</th>
              </tr>
            </thead>
            <tbody>
              {checkpoints.map((c) => (
                <tr key={c.id}>
                  <td className="mono">#{c.latestSequence}</td>
                  <td className="mono">{c.auditChainHash.slice(0, 24)}...</td>
                  <td>
                    <StatusBadge status={c.status} label={c.checkpointCode} />
                  </td>
                  <td>{new Date(c.anchoredAt).toLocaleString()}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </section>
    </div>
  );
}
