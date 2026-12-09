import { useCallback, useEffect, useState, type FormEvent } from 'react';
import {
  extractApiErrorMessage,
  fetchUserDetailsAdmin,
  fetchUsersAdmin,
  provisionStaffUserAdmin,
  updateUserRoleAdmin,
  updateUserStatusAdmin,
} from '../../api/client';
import { AlertBanner } from '../../components/AlertBanner';
import { DataTable, type ColumnDef } from '../../components/DataTable';
import { LoadingSkeleton } from '../../components/LoadingSkeleton';
import { ConfirmDialog, Modal } from '../../components/Modal';
import { StatusBadge } from '../../components/StatusBadge';
import { useAuth } from '../../context/AuthContext';
import { useToast } from '../../context/ToastContext';
import type {
  AdminUserDetailResponse,
  PagedResponse,
  ProvisionStaffResponse,
  Role,
  UserResponse,
} from '../../types/api';

export function AdminUsersPanel() {
  const { user: currentUser } = useAuth();
  const { showToast } = useToast();

  const [pagedUsers, setPagedUsers] = useState<PagedResponse<UserResponse> | null>(null);
  const [roleFilter, setRoleFilter] = useState<Role | ''>('');
  const [search, setSearch] = useState('');
  const [page, setPage] = useState(0);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);

  const [selectedUser, setSelectedUser] = useState<AdminUserDetailResponse | null>(null);
  const [detailLoading, setDetailLoading] = useState(false);

  const [provisionOpen, setProvisionOpen] = useState(false);
  const [staffName, setStaffName] = useState('');
  const [staffEmail, setStaffEmail] = useState('');
  const [staffRole, setStaffRole] = useState<'ADMIN' | 'AUDITOR'>('AUDITOR');
  const [provisionMode, setProvisionMode] = useState<'INVITE' | 'TEMP_PASSWORD'>('INVITE');
  const [tempPassword, setTempPassword] = useState('');
  const [provisionBusy, setProvisionBusy] = useState(false);
  const [provisionResult, setProvisionResult] = useState<ProvisionStaffResponse | null>(null);

  const [confirmState, setConfirmState] = useState<{
    type: 'STATUS' | 'ROLE';
    target: UserResponse;
    nextEnabled?: boolean;
    nextLocked?: boolean;
    nextRole?: Role;
  } | null>(null);
  const [confirmBusy, setConfirmBusy] = useState(false);

  const loadUsers = useCallback(async () => {
    setLoading(true);
    try {
      const res = await fetchUsersAdmin({
        role: roleFilter,
        search: search.trim() || undefined,
        page,
        size: 12,
      });
      setPagedUsers(res);
      setError(null);
    } catch (err) {
      setError(extractApiErrorMessage(err, 'Unable to load users directory'));
    } finally {
      setLoading(false);
    }
  }, [roleFilter, search, page]);

  useEffect(() => {
    loadUsers();
  }, [loadUsers]);

  const openDetails = async (userId: string) => {
    setDetailLoading(true);
    setSelectedUser(null);
    try {
      setSelectedUser(await fetchUserDetailsAdmin(userId));
    } catch (err) {
      showToast(extractApiErrorMessage(err, 'Unable to load user details'), 'danger');
    } finally {
      setDetailLoading(false);
    }
  };

  const handleProvision = async (e: FormEvent) => {
    e.preventDefault();
    setProvisionBusy(true);
    setProvisionResult(null);
    try {
      const res = await provisionStaffUserAdmin({
        name: staffName.trim(),
        email: staffEmail.trim(),
        role: staffRole,
        temporaryPassword: provisionMode === 'TEMP_PASSWORD' ? tempPassword : undefined,
        generateInvitationToken: provisionMode === 'INVITE',
      });
      setProvisionResult(res);
      setStaffName('');
      setStaffEmail('');
      setTempPassword('');
      showToast(`Provisioned ${res.user.role} account for ${res.user.email}`, 'success');
      await loadUsers();
    } catch (err) {
      showToast(extractApiErrorMessage(err, 'Failed to provision staff account'), 'danger');
    } finally {
      setProvisionBusy(false);
    }
  };

  const handleConfirm = async (reason: string) => {
    if (!confirmState) return;
    setConfirmBusy(true);
    try {
      if (confirmState.type === 'STATUS') {
        await updateUserStatusAdmin(
          confirmState.target.id,
          Boolean(confirmState.nextEnabled),
          Boolean(confirmState.nextLocked),
          reason,
        );
        showToast(`Updated status for ${confirmState.target.email}`, 'success');
      } else if (confirmState.nextRole) {
        await updateUserRoleAdmin(confirmState.target.id, confirmState.nextRole, reason);
        showToast(`Updated role for ${confirmState.target.email} to ${confirmState.nextRole}`, 'success');
      }
      setConfirmState(null);
      await loadUsers();
    } catch (err) {
      showToast(extractApiErrorMessage(err, 'Failed to update user'), 'danger');
    } finally {
      setConfirmBusy(false);
    }
  };

  const columns: ColumnDef<UserResponse>[] = [
    {
      key: 'name',
      header: 'User',
      render: (u) => (
        <div>
          <strong>{u.name}</strong>
          <div className="helper-text" style={{ marginTop: 0 }}>
            {u.email}
          </div>
        </div>
      ),
    },
    {
      key: 'role',
      header: 'Role',
      render: (u) => <StatusBadge status={u.role} />,
    },
    {
      key: 'state',
      header: 'Posture',
      render: (u) => (
        <div className="action-row">
          <StatusBadge status={u.enabled === false ? 'DISABLED' : 'ENABLED'} />
          {u.locked && <StatusBadge status="LOCKED" />}
          {u.mustChangePassword && <StatusBadge status="PENDING" label="NEEDS ACTIVATION / PW CHANGE" />}
        </div>
      ),
    },
    {
      key: 'createdAt',
      header: 'Created',
      render: (u) => new Date(u.createdAt).toLocaleDateString(),
    },
    {
      key: 'actions',
      header: 'Controls',
      render: (u) => {
        const isSelf = currentUser?.id === u.id;
        return (
          <div className="action-row">
            <button type="button" className="btn-secondary btn-sm" onClick={() => openDetails(u.id)}>
              Inspect
            </button>
            {!isSelf && (
              <>
                <button
                  type="button"
                  className="btn-secondary btn-sm"
                  onClick={() =>
                    setConfirmState({
                      type: 'STATUS',
                      target: u,
                      nextEnabled: u.enabled !== false,
                      nextLocked: !Boolean(u.locked),
                    })
                  }
                >
                  {u.locked ? 'Unlock' : 'Lock'}
                </button>
                <button
                  type="button"
                  className="btn-secondary btn-sm"
                  onClick={() =>
                    setConfirmState({
                      type: 'STATUS',
                      target: u,
                      nextEnabled: u.enabled === false,
                      nextLocked: Boolean(u.locked),
                    })
                  }
                >
                  {u.enabled === false ? 'Enable' : 'Disable'}
                </button>
                {u.role !== 'AUDITOR' && (
                  <button
                    type="button"
                    className="btn-secondary btn-sm"
                    onClick={() =>
                      setConfirmState({ type: 'ROLE', target: u, nextRole: 'AUDITOR' })
                    }
                  >
                    Set Auditor
                  </button>
                )}
              </>
            )}
          </div>
        );
      },
    },
  ];

  return (
    <div className="page-stack">
      <section className="card">
        <div className="kpi-top" style={{ marginBottom: '0.85rem' }}>
          <div>
            <h2>Users & Controlled Staff Provisioning</h2>
            <p className="subtitle">
              Self-registration always assigns CUSTOMER; only Admins can provision ADMIN or AUDITOR credentials.
            </p>
          </div>
          <button
            type="button"
            className="btn-primary"
            onClick={() => {
              setProvisionResult(null);
              setProvisionOpen(true);
            }}
          >
            + Provision Admin / Auditor
          </button>
        </div>

        <div className="form-grid" style={{ marginBottom: '0.9rem' }}>
          <label className="field">
            <span>Filter by Role</span>
            <select
              value={roleFilter}
              onChange={(e) => {
                setRoleFilter(e.target.value as Role | '');
                setPage(0);
              }}
            >
              <option value="">All Roles</option>
              <option value="CUSTOMER">CUSTOMER</option>
              <option value="ADMIN">ADMIN</option>
              <option value="AUDITOR">AUDITOR</option>
            </select>
          </label>
          <label className="field">
            <span>Search Name or Email</span>
            <input
              type="text"
              value={search}
              onChange={(e) => {
                setSearch(e.target.value);
                setPage(0);
              }}
              placeholder="Search email or full name..."
            />
          </label>
        </div>

        {error && <AlertBanner tone="danger">{error}</AlertBanner>}

        <DataTable
          rows={pagedUsers?.content ?? []}
          columns={columns}
          rowKey={(u) => u.id}
          loading={loading}
          page={pagedUsers?.page}
          totalPages={pagedUsers?.totalPages}
          totalElements={pagedUsers?.totalElements}
          onPageChange={setPage}
        />
      </section>

      <Modal
        open={provisionOpen}
        title="Provision Admin or Auditor Staff Account"
        onClose={() => setProvisionOpen(false)}
      >
        <form className="form-stack" onSubmit={handleProvision}>
          <label className="field">
            <span>Staff Full Name</span>
            <input
              type="text"
              value={staffName}
              onChange={(e) => setStaffName(e.target.value)}
              required
              minLength={2}
              placeholder="e.g. Priya Menon"
            />
          </label>
          <label className="field">
            <span>Work Email</span>
            <input
              type="email"
              value={staffEmail}
              onChange={(e) => setStaffEmail(e.target.value)}
              required
              placeholder="priya.auditor@solvexa.internal"
            />
          </label>
          <div className="form-grid">
            <label className="field">
              <span>Role</span>
              <select
                value={staffRole}
                onChange={(e) => setStaffRole(e.target.value as 'ADMIN' | 'AUDITOR')}
              >
                <option value="AUDITOR">AUDITOR (Read-Only Assurance)</option>
                <option value="ADMIN">ADMIN (Platform Operator)</option>
              </select>
            </label>
            <label className="field">
              <span>Onboarding Mode</span>
              <select
                value={provisionMode}
                onChange={(e) => setProvisionMode(e.target.value as 'INVITE' | 'TEMP_PASSWORD')}
              >
                <option value="INVITE">One-Time Activation Token (Recommended)</option>
                <option value="TEMP_PASSWORD">Temporary Password (Force Change)</option>
              </select>
            </label>
          </div>
          {provisionMode === 'TEMP_PASSWORD' && (
            <label className="field">
              <span>Temporary Password</span>
              <input
                type="password"
                value={tempPassword}
                onChange={(e) => setTempPassword(e.target.value)}
                required
                minLength={8}
                placeholder="Min 8 chars — staff forced to update on login"
              />
            </label>
          )}
          <button type="submit" className="btn-primary" disabled={provisionBusy}>
            {provisionBusy ? 'Provisioning...' : 'Provision Staff Account'}
          </button>
        </form>

        {provisionResult && (
          <div className="status-panel">
            <strong>Staff Account Provisioned</strong>
            <dl className="status-grid" style={{ marginTop: '0.5rem' }}>
              <dt>User</dt>
              <dd>{provisionResult.user.email}</dd>
              <dt>Role</dt>
              <dd>
                <StatusBadge status={provisionResult.user.role} />
              </dd>
              {provisionResult.invitationToken && (
                <>
                  <dt>Activation Token</dt>
                  <dd className="mono" style={{ wordBreak: 'break-all' }}>
                    {provisionResult.invitationToken}
                  </dd>
                  <dt>Expires At</dt>
                  <dd>{provisionResult.invitationExpiresAt}</dd>
                </>
              )}
            </dl>
            <p className="helper-text">
              Share the activation link `/activate?email={encodeURIComponent(provisionResult.user.email)}`
              so the staff member can set their personal password.
            </p>
          </div>
        )}
      </Modal>

      <Modal
        open={detailLoading || Boolean(selectedUser)}
        title={selectedUser ? `User Inspector — ${selectedUser.user.name}` : 'Loading User...'}
        onClose={() => setSelectedUser(null)}
      >
        {detailLoading ? (
          <LoadingSkeleton rows={3} />
        ) : (
          selectedUser && (
            <div className="form-stack">
              <dl className="status-grid">
                <dt>User ID</dt>
                <dd className="mono">{selectedUser.user.id}</dd>
                <dt>Email</dt>
                <dd>{selectedUser.user.email}</dd>
                <dt>Role</dt>
                <dd>
                  <StatusBadge status={selectedUser.user.role} />
                </dd>
                <dt>Member Since</dt>
                <dd>{new Date(selectedUser.user.createdAt).toLocaleString()}</dd>
              </dl>
              <h3>Associated Financial Accounts ({selectedUser.accounts.length})</h3>
              {selectedUser.accounts.length === 0 ? (
                <p className="helper-text">No financial custody accounts.</p>
              ) : (
                <table className="data-table">
                  <thead>
                    <tr>
                      <th>Account</th>
                      <th>Currency</th>
                      <th>Status</th>
                    </tr>
                  </thead>
                  <tbody>
                    {selectedUser.accounts.map((a) => (
                      <tr key={a.id}>
                        <td className="mono">{a.accountNumber}</td>
                        <td>{a.currency}</td>
                        <td>
                          <StatusBadge status={a.status} />
                        </td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              )}
            </div>
          )
        )}
      </Modal>

      <ConfirmDialog
        open={Boolean(confirmState)}
        title={
          confirmState?.type === 'ROLE'
            ? `Change Role for ${confirmState.target.name}`
            : `Update Security Status for ${confirmState?.target.name}`
        }
        message={
          confirmState?.type === 'ROLE'
            ? `Assign role ${confirmState.nextRole} to ${confirmState.target.email}. This action is recorded in the hash-chained audit log.`
            : `Update account flags (enabled=${confirmState?.nextEnabled}, locked=${confirmState?.nextLocked}) for ${confirmState?.target.email}.`
        }
        confirmLabel="Apply Change"
        danger={confirmState?.nextEnabled === false || confirmState?.nextLocked === true}
        requireReason
        busy={confirmBusy}
        onCancel={() => setConfirmState(null)}
        onConfirm={handleConfirm}
      />
    </div>
  );
}
