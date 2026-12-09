import { useCallback, useEffect, useMemo, useState } from 'react';
import {
  extractApiErrorMessage,
  fetchAllAccountsAdmin,
  updateAccountStatusAdmin,
} from '../../api/client';
import { AlertBanner } from '../../components/AlertBanner';
import { DataTable, type ColumnDef } from '../../components/DataTable';
import { ConfirmDialog } from '../../components/Modal';
import { StatusBadge } from '../../components/StatusBadge';
import { useToast } from '../../context/ToastContext';
import type { AccountResponse, AccountStatus } from '../../types/api';

export function AdminAccountsPanel() {
  const { showToast } = useToast();
  const [accounts, setAccounts] = useState<AccountResponse[]>([]);
  const [statusFilter, setStatusFilter] = useState<AccountStatus | ''>('');
  const [search, setSearch] = useState('');
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);

  const [pendingAction, setPendingAction] = useState<{
    account: AccountResponse;
    targetStatus: AccountStatus;
  } | null>(null);
  const [busy, setBusy] = useState(false);

  const loadAccounts = useCallback(async () => {
    setLoading(true);
    try {
      setAccounts(await fetchAllAccountsAdmin());
      setError(null);
    } catch (err) {
      setError(extractApiErrorMessage(err, 'Unable to load custody accounts'));
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    loadAccounts();
  }, [loadAccounts]);

  const filtered = useMemo(() => {
    const q = search.trim().toLowerCase();
    return accounts.filter((a) => {
      if (statusFilter && a.status !== statusFilter) return false;
      if (!q) return true;
      return (
        a.accountNumber.toLowerCase().includes(q) ||
        a.ownerEmail.toLowerCase().includes(q) ||
        a.ownerName.toLowerCase().includes(q)
      );
    });
  }, [accounts, statusFilter, search]);

  const confirmStatusChange = async (reason: string) => {
    if (!pendingAction) return;
    setBusy(true);
    try {
      const updated = await updateAccountStatusAdmin(
        pendingAction.account.id,
        pendingAction.targetStatus,
        reason,
      );
      showToast(`Account ${updated.accountNumber} marked ${updated.status}`, 'success');
      setPendingAction(null);
      await loadAccounts();
    } catch (err) {
      showToast(extractApiErrorMessage(err, 'Failed to change account status'), 'danger');
    } finally {
      setBusy(false);
    }
  };

  const columns: ColumnDef<AccountResponse>[] = [
    {
      key: 'number',
      header: 'Account Number',
      render: (a) => <span className="mono">{a.accountNumber}</span>,
    },
    {
      key: 'owner',
      header: 'Owner',
      render: (a) => (
        <div>
          <strong>{a.ownerName}</strong>
          <div className="helper-text" style={{ marginTop: 0 }}>
            {a.ownerEmail}
          </div>
        </div>
      ),
    },
    {
      key: 'currency',
      header: 'Currency',
      render: (a) => a.currency,
    },
    {
      key: 'status',
      header: 'Status',
      render: (a) => <StatusBadge status={a.status} />,
    },
    {
      key: 'created',
      header: 'Opened',
      render: (a) => new Date(a.createdAt).toLocaleDateString(),
    },
    {
      key: 'actions',
      header: 'Lifecycle Controls',
      render: (a) => (
        <div className="action-row">
          {a.status === 'ACTIVE' && (
            <button
              type="button"
              className="btn-secondary btn-sm"
              onClick={() => setPendingAction({ account: a, targetStatus: 'FROZEN' })}
            >
              Freeze
            </button>
          )}
          {a.status === 'FROZEN' && (
            <button
              type="button"
              className="btn-secondary btn-sm"
              onClick={() => setPendingAction({ account: a, targetStatus: 'ACTIVE' })}
            >
              Unfreeze
            </button>
          )}
          {a.status !== 'CLOSED' && (
            <button
              type="button"
              className="btn-danger btn-sm"
              onClick={() => setPendingAction({ account: a, targetStatus: 'CLOSED' })}
            >
              Close
            </button>
          )}
        </div>
      ),
    },
  ];

  return (
    <div className="page-stack">
      <section className="card">
        <h2>Customer Account Lifecycle Management</h2>
        <p className="subtitle" style={{ marginBottom: '0.9rem' }}>
          Freeze suspicious accounts, restore access, or close zero-balance accounts with mandatory audit
          justification.
        </p>

        <div className="form-grid" style={{ marginBottom: '0.9rem' }}>
          <label className="field">
            <span>Status Filter</span>
            <select
              value={statusFilter}
              onChange={(e) => setStatusFilter(e.target.value as AccountStatus | '')}
            >
              <option value="">All Statuses</option>
              <option value="ACTIVE">ACTIVE</option>
              <option value="FROZEN">FROZEN</option>
              <option value="CLOSED">CLOSED</option>
            </select>
          </label>
          <label className="field">
            <span>Search Account or Owner</span>
            <input
              type="text"
              value={search}
              onChange={(e) => setSearch(e.target.value)}
              placeholder="VL..., owner name, email"
            />
          </label>
        </div>

        {error && <AlertBanner tone="danger">{error}</AlertBanner>}

        <DataTable
          rows={filtered}
          columns={columns}
          rowKey={(a) => a.id}
          loading={loading}
          emptyTitle="No matching accounts"
          emptyDescription="Adjust filters or create customer accounts first."
        />
      </section>

      <ConfirmDialog
        open={Boolean(pendingAction)}
        title={`Confirm ${pendingAction?.targetStatus} Status`}
        message={`Transition account ${pendingAction?.account.accountNumber} (${pendingAction?.account.ownerEmail}) from ${pendingAction?.account.status} to ${pendingAction?.targetStatus}. Closing an account requires a zero ledger balance.`}
        confirmLabel={`Mark ${pendingAction?.targetStatus}`}
        danger={pendingAction?.targetStatus !== 'ACTIVE'}
        requireReason
        busy={busy}
        onCancel={() => setPendingAction(null)}
        onConfirm={confirmStatusChange}
      />
    </div>
  );
}
