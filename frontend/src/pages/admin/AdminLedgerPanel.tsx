import { useCallback, useEffect, useState, type FormEvent } from 'react';
import {
  extractApiErrorMessage,
  fetchAdminLedgerAccounts,
  fetchAdminLedgerEntries,
  reverseTransactionAdmin,
} from '../../api/client';
import { AlertBanner } from '../../components/AlertBanner';
import { DataTable, type ColumnDef } from '../../components/DataTable';
import { StatusBadge } from '../../components/StatusBadge';
import { useToast } from '../../context/ToastContext';
import type {
  AdminLedgerAccountResponse,
  LedgerEntryResponse,
  PagedResponse,
} from '../../types/api';
import { createIdempotencyKey, formatMinorUnits, parseMajorToMinorUnits } from '../../utils/currency';

export function AdminLedgerPanel() {
  const { showToast } = useToast();
  const [ledgerAccounts, setLedgerAccounts] = useState<AdminLedgerAccountResponse[]>([]);
  const [pagedEntries, setPagedEntries] = useState<PagedResponse<LedgerEntryResponse> | null>(null);
  const [ledgerAccountFilter, setLedgerAccountFilter] = useState('');
  const [sideFilter, setSideFilter] = useState<'DEBIT' | 'CREDIT' | ''>('');
  const [page, setPage] = useState(0);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);

  const [originalTxId, setOriginalTxId] = useState('');
  const [reversalReason, setReversalReason] = useState('');
  const [partialAmountInput, setPartialAmountInput] = useState('');
  const [reversing, setReversing] = useState(false);

  const loadLedger = useCallback(async () => {
    setLoading(true);
    try {
      const [acctList, entryRes] = await Promise.all([
        fetchAdminLedgerAccounts('INR'),
        fetchAdminLedgerEntries({
          ledgerAccountId: ledgerAccountFilter || undefined,
          side: sideFilter,
          page,
          size: 20,
        }),
      ]);
      setLedgerAccounts(acctList);
      setPagedEntries(entryRes);
      setError(null);
    } catch (err) {
      setError(extractApiErrorMessage(err, 'Unable to load ledger accounts and journal entries'));
    } finally {
      setLoading(false);
    }
  }, [ledgerAccountFilter, sideFilter, page]);

  useEffect(() => {
    loadLedger();
  }, [loadLedger]);

  const handleReverse = async (e: FormEvent) => {
    e.preventDefault();
    setReversing(true);
    try {
      let correctedMinor: number | undefined;
      if (partialAmountInput.trim()) {
        const parsed = parseMajorToMinorUnits(partialAmountInput);
        if (!parsed) {
          showToast('Corrected amount must be valid INR decimal', 'danger');
          setReversing(false);
          return;
        }
        correctedMinor = parsed;
      }
      await reverseTransactionAdmin(
        {
          originalTransactionId: originalTxId.trim(),
          reason: reversalReason.trim(),
          correctedAmountMinor: correctedMinor,
        },
        createIdempotencyKey(),
      );
      showToast('Compensating reversal transaction posted.', 'success');
      setOriginalTxId('');
      setReversalReason('');
      setPartialAmountInput('');
      await loadLedger();
    } catch (err) {
      showToast(extractApiErrorMessage(err, 'Reversal failed'), 'danger');
    } finally {
      setReversing(false);
    }
  };

  const entryColumns: ColumnDef<LedgerEntryResponse>[] = [
    {
      key: 'posted',
      header: 'Posted At',
      render: (e) => new Date(e.postedAt || e.createdAt).toLocaleString(),
    },
    {
      key: 'side',
      header: 'Side',
      render: (e) => (
        <StatusBadge
          status={e.entrySide === 'CREDIT' ? 'COMPLETED' : 'PENDING'}
          label={e.entrySide}
        />
      ),
    },
    {
      key: 'ledgerAccount',
      header: 'Ledger Account',
      render: (e) => (
        <div>
          <div>{e.ledgerAccountName}</div>
          <span className="mono">{e.ledgerAccountId.slice(0, 12)}...</span>
        </div>
      ),
    },
    {
      key: 'tx',
      header: 'Transaction ID',
      render: (e) => <span className="mono">{e.transactionId.slice(0, 12)}...</span>,
    },
    {
      key: 'amount',
      header: 'Amount',
      align: 'right',
      render: (e) => <strong>{formatMinorUnits(e.amountMinor, e.currency)}</strong>,
    },
  ];

  return (
    <div className="page-stack">
      {error && <AlertBanner tone="danger">{error}</AlertBanner>}

      <section className="card">
        <h2>Chart of Ledger Accounts ({ledgerAccounts.length})</h2>
        <p className="subtitle" style={{ marginBottom: '0.85rem' }}>
          Double-entry debit and credit totals derived directly from immutable `ledger_entries`.
        </p>
        <div className="table-wrap">
          <table className="data-table">
            <thead>
              <tr>
                <th>Name</th>
                <th>Type</th>
                <th>Owner / Scope</th>
                <th className="num">Total Debits</th>
                <th className="num">Total Credits</th>
                <th className="num">Derived Balance</th>
              </tr>
            </thead>
            <tbody>
              {ledgerAccounts.map((acc) => (
                <tr key={acc.id}>
                  <td>
                    <strong>{acc.accountName}</strong>
                    {acc.ownerAccountNumber && (
                      <div className="mono">{acc.ownerAccountNumber}</div>
                    )}
                  </td>
                  <td>
                    <StatusBadge
                      status={acc.accountType === 'BANK_CASH_ASSET' ? 'VERIFIED' : 'ACTIVE'}
                      label={acc.accountType}
                    />
                  </td>
                  <td>{acc.ownerName || 'Platform General Ledger'}</td>
                  <td className="num">{formatMinorUnits(acc.totalDebitsMinor, acc.currency)}</td>
                  <td className="num">{formatMinorUnits(acc.totalCreditsMinor, acc.currency)}</td>
                  <td className="num">
                    <strong>{formatMinorUnits(acc.balanceMinor, acc.currency)}</strong>
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </section>

      <div className="grid-2">
        <section className="card">
          <h2>Immutable Ledger Entries Journal</h2>
          <div className="form-grid" style={{ margin: '0.75rem 0' }}>
            <label className="field">
              <span>Ledger Account</span>
              <select
                value={ledgerAccountFilter}
                onChange={(e) => {
                  setLedgerAccountFilter(e.target.value);
                  setPage(0);
                }}
              >
                <option value="">All Ledger Accounts</option>
                {ledgerAccounts.map((a) => (
                  <option key={a.id} value={a.id}>
                    {a.accountName} ({a.accountType})
                  </option>
                ))}
              </select>
            </label>
            <label className="field">
              <span>Posting Side</span>
              <select
                value={sideFilter}
                onChange={(e) => {
                  setSideFilter(e.target.value as 'DEBIT' | 'CREDIT' | '');
                  setPage(0);
                }}
              >
                <option value="">DEBIT & CREDIT</option>
                <option value="DEBIT">DEBIT only</option>
                <option value="CREDIT">CREDIT only</option>
              </select>
            </label>
          </div>
          <DataTable
            rows={pagedEntries?.content ?? []}
            columns={entryColumns}
            rowKey={(e) => e.id}
            loading={loading}
            page={pagedEntries?.page}
            totalPages={pagedEntries?.totalPages}
            totalElements={pagedEntries?.totalElements}
            onPageChange={setPage}
          />
        </section>

        <section className="card">
          <h2>Post Compensating Reversal</h2>
          <p className="subtitle" style={{ marginBottom: '0.85rem' }}>
            Ledger rows are strictly immutable. Corrections append balanced compensating REVERSAL entries.
          </p>
          <form className="form-stack" onSubmit={handleReverse}>
            <label className="field">
              <span>Original Transaction UUID</span>
              <input
                type="text"
                className="mono"
                value={originalTxId}
                onChange={(e) => setOriginalTxId(e.target.value)}
                required
                placeholder="Paste completed transaction UUID"
              />
            </label>
            <label className="field">
              <span>Corrected / Reversal Amount INR (Optional, defaults to full)</span>
              <input
                type="text"
                value={partialAmountInput}
                onChange={(e) => setPartialAmountInput(e.target.value)}
                placeholder="Leave blank for full reversal"
              />
            </label>
            <label className="field">
              <span>Mandatory Audit Reason</span>
              <textarea
                value={reversalReason}
                onChange={(e) => setReversalReason(e.target.value)}
                required
                minLength={3}
                placeholder="e.g. Duplicate external settlement correction"
              />
            </label>
            <button type="submit" className="btn-danger" disabled={reversing}>
              {reversing ? 'Posting Reversal...' : 'Submit Compensating Reversal'}
            </button>
          </form>
        </section>
      </div>
    </div>
  );
}
