import { useCallback, useEffect, useState } from 'react';
import {
  extractApiErrorMessage,
  fetchAllTransactionsPagedAdmin,
  fetchTransactionEntries,
} from '../../api/client';
import { AlertBanner } from '../../components/AlertBanner';
import { DataTable, type ColumnDef } from '../../components/DataTable';
import { LoadingSkeleton } from '../../components/LoadingSkeleton';
import { Modal } from '../../components/Modal';
import { StatusBadge } from '../../components/StatusBadge';
import type {
  LedgerEntryResponse,
  PagedResponse,
  TransactionResponse,
  TransactionStatus,
  TransactionType,
} from '../../types/api';
import { formatMinorUnits } from '../../utils/currency';

export function AdminTransactionsPanel() {
  const [pagedTx, setPagedTx] = useState<PagedResponse<TransactionResponse> | null>(null);
  const [type, setType] = useState<TransactionType | ''>('');
  const [status, setStatus] = useState<TransactionStatus | ''>('');
  const [search, setSearch] = useState('');
  const [page, setPage] = useState(0);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);

  const [selectedTx, setSelectedTx] = useState<TransactionResponse | null>(null);
  const [entries, setEntries] = useState<LedgerEntryResponse[]>([]);
  const [entriesLoading, setEntriesLoading] = useState(false);

  const load = useCallback(async () => {
    setLoading(true);
    try {
      const res = await fetchAllTransactionsPagedAdmin({
        type,
        status,
        search: search.trim() || undefined,
        page,
        size: 20,
      });
      setPagedTx(res);
      setError(null);
    } catch (err) {
      setError(extractApiErrorMessage(err, 'Unable to load platform transactions'));
    } finally {
      setLoading(false);
    }
  }, [type, status, search, page]);

  useEffect(() => {
    load();
  }, [load]);

  const inspect = async (tx: TransactionResponse) => {
    setSelectedTx(tx);
    setEntriesLoading(true);
    try {
      setEntries(await fetchTransactionEntries(tx.id));
    } catch {
      setEntries([]);
    } finally {
      setEntriesLoading(false);
    }
  };

  const columns: ColumnDef<TransactionResponse>[] = [
    {
      key: 'created',
      header: 'Timestamp',
      render: (tx) => new Date(tx.createdAt).toLocaleString(),
    },
    {
      key: 'type',
      header: 'Type',
      render: (tx) => <strong>{tx.transactionType}</strong>,
    },
    {
      key: 'src',
      header: 'Source',
      render: (tx) => <span className="mono">{tx.sourceAccountNumber ?? 'Bank Cash'}</span>,
    },
    {
      key: 'dst',
      header: 'Destination',
      render: (tx) => <span className="mono">{tx.destinationAccountNumber ?? 'Bank Cash'}</span>,
    },
    {
      key: 'amount',
      header: 'Amount',
      align: 'right',
      render: (tx) => <strong>{formatMinorUnits(tx.amountMinor, tx.currency)}</strong>,
    },
    {
      key: 'status',
      header: 'Status',
      render: (tx) => <StatusBadge status={tx.status} />,
    },
  ];

  return (
    <div className="page-stack">
      <section className="card">
        <h2>Platform Transactions Monitor</h2>
        <p className="subtitle" style={{ marginBottom: '0.9rem' }}>
          Click any transaction row to inspect its double-entry journal postings and copy UUIDs for reversal.
        </p>

        <div className="form-grid" style={{ marginBottom: '0.9rem' }}>
          <label className="field">
            <span>Type</span>
            <select
              value={type}
              onChange={(e) => {
                setType(e.target.value as TransactionType | '');
                setPage(0);
              }}
            >
              <option value="">All Types</option>
              <option value="DEPOSIT">DEPOSIT</option>
              <option value="WITHDRAWAL">WITHDRAWAL</option>
              <option value="TRANSFER">TRANSFER</option>
              <option value="REVERSAL">REVERSAL</option>
            </select>
          </label>
          <label className="field">
            <span>Status</span>
            <select
              value={status}
              onChange={(e) => {
                setStatus(e.target.value as TransactionStatus | '');
                setPage(0);
              }}
            >
              <option value="">All Statuses</option>
              <option value="COMPLETED">COMPLETED</option>
              <option value="PENDING">PENDING</option>
              <option value="FAILED">FAILED</option>
            </select>
          </label>
          <label className="field">
            <span>Search</span>
            <input
              type="text"
              value={search}
              onChange={(e) => {
                setSearch(e.target.value);
                setPage(0);
              }}
              placeholder="Account VL... or idempotency key"
            />
          </label>
        </div>

        {error && <AlertBanner tone="danger">{error}</AlertBanner>}

        <DataTable
          rows={pagedTx?.content ?? []}
          columns={columns}
          rowKey={(t) => t.id}
          loading={loading}
          onRowClick={inspect}
          page={pagedTx?.page}
          totalPages={pagedTx?.totalPages}
          totalElements={pagedTx?.totalElements}
          onPageChange={setPage}
        />
      </section>

      <Modal
        open={Boolean(selectedTx)}
        title={selectedTx ? `Transaction Inspector — ${selectedTx.transactionType}` : 'Inspector'}
        onClose={() => setSelectedTx(null)}
      >
        {selectedTx && (
          <div className="form-stack">
            <dl className="status-grid">
              <dt>Transaction ID</dt>
              <dd className="mono">{selectedTx.id}</dd>
              <dt>Idempotency Key</dt>
              <dd className="mono">{selectedTx.idempotencyKey}</dd>
              <dt>Amount</dt>
              <dd className="num">{formatMinorUnits(selectedTx.amountMinor, selectedTx.currency)}</dd>
              <dt>Status</dt>
              <dd>
                <StatusBadge status={selectedTx.status} />
              </dd>
            </dl>
            {entriesLoading ? (
              <LoadingSkeleton rows={2} />
            ) : (
              <table className="data-table">
                <thead>
                  <tr>
                    <th>Side</th>
                    <th>Ledger Account</th>
                    <th className="num">Amount</th>
                    <th>Posted</th>
                  </tr>
                </thead>
                <tbody>
                  {entries.map((e) => (
                    <tr key={e.id}>
                      <td>
                        <StatusBadge
                          status={e.entrySide === 'CREDIT' ? 'COMPLETED' : 'PENDING'}
                          label={e.entrySide}
                        />
                      </td>
                      <td>
                        <div>{e.ledgerAccountName}</div>
                        <div className="mono">{e.ledgerAccountId.slice(0, 14)}...</div>
                      </td>
                      <td className="num">{formatMinorUnits(e.amountMinor, selectedTx.currency)}</td>
                      <td>{new Date(e.postedAt || e.createdAt).toLocaleString()}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            )}
          </div>
        )}
      </Modal>
    </div>
  );
}
