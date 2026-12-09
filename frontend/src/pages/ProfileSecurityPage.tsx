import { useState, type FormEvent } from 'react';
import { useNavigate } from 'react-router-dom';
import { changePassword, extractApiErrorMessage } from '../api/client';
import { AlertBanner } from '../components/AlertBanner';
import { StatusBadge } from '../components/StatusBadge';
import { useAuth } from '../context/AuthContext';
import { useToast } from '../context/ToastContext';

export function ProfileSecurityPage() {
  const { user, refreshProfile, logout } = useAuth();
  const { showToast } = useToast();
  const navigate = useNavigate();

  const [currentPassword, setCurrentPassword] = useState('');
  const [newPassword, setNewPassword] = useState('');
  const [confirmPassword, setConfirmPassword] = useState('');
  const [submitting, setSubmitting] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [success, setSuccess] = useState<string | null>(null);

  if (!user) return null;

  const handlePasswordChange = async (event: FormEvent) => {
    event.preventDefault();
    setError(null);
    setSuccess(null);

    if (newPassword !== confirmPassword) {
      setError('New password and confirmation password must match.');
      return;
    }

    setSubmitting(true);
    try {
      await changePassword({ currentPassword, newPassword, confirmPassword });
      setCurrentPassword('');
      setNewPassword('');
      setConfirmPassword('');
      await refreshProfile?.();
      setSuccess('Password updated successfully.');
      showToast('Password updated.', 'success');
    } catch (err) {
      setError(extractApiErrorMessage(err, 'Failed to change password'));
    } finally {
      setSubmitting(false);
    }
  };

  const handleLogout = async () => {
    await logout();
    navigate('/login');
  };

  return (
    <div className="page-stack">
      <section className="page-header">
        <div>
          <h1>Profile & Security</h1>
          <p className="subtitle">Identity attributes, RBAC role posture, and credential management.</p>
        </div>
        <button type="button" className="btn-danger" onClick={handleLogout}>
          Sign Out & Revoke Token
        </button>
      </section>

      <div className="grid-2">
        <section className="card">
          <h2>Identity Profile</h2>
          <dl className="status-grid" style={{ marginTop: '0.75rem' }}>
            <dt>Full Name</dt>
            <dd>{user.name}</dd>
            <dt>Email</dt>
            <dd>{user.email}</dd>
            <dt>Assigned Role</dt>
            <dd>
              <StatusBadge status={user.role} />
            </dd>
            <dt>Account State</dt>
            <dd>
              <StatusBadge
                status={user.locked ? 'LOCKED' : user.enabled === false ? 'DISABLED' : 'ENABLED'}
              />
            </dd>
            <dt>Member Since</dt>
            <dd>{new Date(user.createdAt).toLocaleString()}</dd>
          </dl>
        </section>

        <section className="card">
          <h2>Update Password</h2>
          <p className="subtitle" style={{ marginBottom: '0.85rem' }}>
            Credentials are stored as BCrypt hashes and never returned by API endpoints.
          </p>
          <form className="form-stack" onSubmit={handlePasswordChange}>
            <label className="field">
              <span>Current Password</span>
              <input
                type="password"
                value={currentPassword}
                onChange={(e) => setCurrentPassword(e.target.value)}
                required
                autoComplete="current-password"
              />
            </label>
            <label className="field">
              <span>New Password</span>
              <input
                type="password"
                value={newPassword}
                onChange={(e) => setNewPassword(e.target.value)}
                required
                minLength={8}
                maxLength={72}
                autoComplete="new-password"
              />
            </label>
            <label className="field">
              <span>Confirm New Password</span>
              <input
                type="password"
                value={confirmPassword}
                onChange={(e) => setConfirmPassword(e.target.value)}
                required
                minLength={8}
                maxLength={72}
                autoComplete="new-password"
              />
            </label>

            {error && <AlertBanner tone="danger">{error}</AlertBanner>}
            {success && <AlertBanner tone="success">{success}</AlertBanner>}

            <button type="submit" className="btn-primary" disabled={submitting}>
              {submitting ? 'Updating Password...' : 'Change Password'}
            </button>
          </form>
        </section>
      </div>
    </div>
  );
}
