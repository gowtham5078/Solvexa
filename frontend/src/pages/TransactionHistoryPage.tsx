import { useCallback, useEffect, useState } from 'react';
import {
  extractApiErrorMessage,
  fetchMyAccounts,
  fetchMyTransactionsPaged,
  fetchTransactionEntries,
} from '../api/client';
import { AlertBanner } from '../components/AlertBanner';
import { DataTable, type ColumnDef } from '../components/DataTable';
import { LoadingSkeleton } from '../components/LoadingSkeleton';
import { Modal } from '../components/Modal';
import { StatusBadge } from '../components/StatusBadge';
import type {
  AccountResponse,
  LedgerEntryResponse,
  PagedResponse,
  TransactionResponse,
  TransactionStatus,
  TransactionType,
} from '../types/api';
import { formatMinorUnits } from '../utils/currency';

export function TransactionHistoryPage() {
  const [accounts, setAccounts] = useState<AccountResponse[]>([]);
  const [pagedData, setPagedData] = useState<PagedResponse<TransactionResponse> | null>(null);
  const [accountId, setAccountId] = useState('');
  const [type, setType] = useState<TransactionType | ''>('');
  const [status, setStatus] = useState<TransactionStatus | ''>('');
  const [search, setSearch] = useState('');
  const [page, setPage] = useState(0);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);

  const [selectedTx, setSelectedTx] = useState<TransactionResponse | null>(null);
  const [txEntries, setTxEntries] = useState<LedgerEntryResponse[]>([]);
  const [entriesLoading, setEntriesLoading] = useState(false);

  const loadHistory = useCallback(async () => {
    setLoading(true);
    try {
      const data = await fetchMyTransactionsPaged({
        accountId: accountId || undefined,
        type,
        status,
        search: search.trim() || undefined,
        page,
        size: 15,
      });
      setPagedData(data);
      setError(null);
    } catch (err) {
      setError(extractApiErrorMessage(err, 'Unable to load transaction history'));
    } finally {
      setLoading(false);
    }
  }, [accountId, type, status, search, page]);

  useEffect(() => {
    fetchMyAccounts().then(setAccounts).catch(() => {});
  }, []);

  useEffect(() => {
    loadHistory();
  }, [loadHistory]);

  const inspectTransaction = async (tx: TransactionResponse) => {
    setSelectedTx(tx);
    setEntriesLoading(true);
    try {
      setTxEntries(await fetchTransactionEntries(tx.id));
    } catch {
      setTxEntries([]);
    } finally {
      setEntriesLoading(false);
    }
  };

  const exportCsv = () => {
    const rows = pagedData?.content ?? [];
    if (rows.length === 0) return;
    const header = ['Date', 'ID', 'Type', 'Source', 'Destination', 'AmountMinor', 'Currency', 'Status'];
    const lines = [
      header.join(','),
      ...rows.map((r) =>
        [
          r.createdAt,
          r.id,
          r.transactionType,
          r.sourceAccountNumber ?? 'Bank Cash',
          r.destinationAccountNumber ?? 'Bank Cash',
          r.amountMinor,
          r.currency,
          r.status,
        ]
          .map((cell) => `"${String(cell).replace(/"/g, '""')}"`)
          .join(','),
      ),
    ];
    const blob = new Blob([lines.join('\n')], { type: 'text/csv;charset=utf-8' });
    const url = URL.createObjectURL(blob);
    const link = document.createElement('a');
    link.href = url;
    link.download = `solvexa-transactions-page-${page + 1}.csv`;
    link.click();
    URL.revokeObjectURL(url);
  };

  const columns: ColumnDef<TransactionResponse>[] = [
    {
      key: 'date',
      header: 'Timestamp',
      render: (tx) => new Date(tx.createdAt).toLocaleString(),
    },
    {
      key: 'type',
      header: 'Type',
      render: (tx) => <strong>{tx.transactionType}</strong>,
    },
    {
      key: 'source',
      header: 'Source',
      render: (tx) => <span className="mono">{tx.sourceAccountNumber ?? 'Bank Cash'}</span>,
    },
    {
      key: 'dest',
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
      <section className="page-header">
        <div>
          <h1>Transaction History</h1>
          <p className="subtitle">
            Search, filter, export, and inspect double-entry ledger lines across all your accounts.
          </p>
        </div>
        <button
          type="button"
          className="btn-secondary"
          disabled={!pagedData || pagedData.content.length === 0}
          onClick={exportCsv}
        >
          Export Page CSV
        </button>
      </section>

      <section className="card">
        <div className="form-grid" style={{ marginBottom: '1rem' }}>
          <label className="field">
            <span>Account</span>
            <select
              value={accountId}
              onChange={(e) => {
                setAccountId(e.target.value);
                setPage(0);
              }}
            >
              <option value="">All Accounts</option>
              {accounts.map((acc) => (
                <option key={acc.id} value={acc.id}>
                  {acc.accountNumber}
                </option>
              ))}
            </select>
          </label>

          <label className="field">
            <span>Transaction Type</span>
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
            <span>Search Account / Reference</span>
            <input
              type="text"
              value={search}
              onChange={(e) => {
                setSearch(e.target.value);
                setPage(0);
              }}
              placeholder="VL... or idempotency key"
            />
          </label>
        </div>

        {error && <AlertBanner tone="danger">{error}</AlertBanner>}

        <DataTable
          rows={pagedData?.content ?? []}
          columns={columns}
          rowKey={(tx) => tx.id}
          loading={loading}
          onRowClick={inspectTransaction}
          page={pagedData?.page}
          totalPages={pagedData?.totalPages}
          totalElements={pagedData?.totalElements}
          onPageChange={setPage}
          emptyTitle="No matching transactions"
          emptyDescription="Try clearing date or type filters."
        />
      </section>

      <Modal
        open={Boolean(selectedTx)}
        title={selectedTx ? `Ledger Entries — ${selectedTx.transactionType}` : 'Ledger Entries'}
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
              <div className="table-wrap">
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
                    {txEntries.map((e) => (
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
              </div>
            )}
          </div>
        )}
      </Modal>
    </div>
  );
}
