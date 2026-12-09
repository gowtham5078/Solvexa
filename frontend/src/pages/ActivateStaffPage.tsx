import { useState, type FormEvent } from 'react';
import { Link, useNavigate, useSearchParams } from 'react-router-dom';
import { extractApiErrorMessage } from '../api/client';
import { AlertBanner } from '../components/AlertBanner';
import { useAuth } from '../context/AuthContext';
import { useToast } from '../context/ToastContext';

export function ActivateStaffPage() {
  const [searchParams] = useSearchParams();
  const { activateStaff } = useAuth();
  const { showToast } = useToast();
  const navigate = useNavigate();

  const [email, setEmail] = useState(searchParams.get('email') ?? '');
  const [invitationToken, setInvitationToken] = useState(searchParams.get('token') ?? '');
  const [password, setPassword] = useState('');
  const [confirmPassword, setConfirmPassword] = useState('');
  const [error, setError] = useState<string | null>(null);
  const [submitting, setSubmitting] = useState(false);

  const handleSubmit = async (event: FormEvent) => {
    event.preventDefault();
    setError(null);
    if (password !== confirmPassword) {
      setError('Passwords do not match.');
      return;
    }

    setSubmitting(true);
    try {
      if (!activateStaff) {
        throw new Error('Staff activation is unavailable');
      }
      const user = await activateStaff({
        email: email.trim(),
        invitationToken: invitationToken.trim(),
        password,
        confirmPassword,
      });
      showToast(`Staff account activated with ${user.role} access.`, 'success');
      navigate(user.role === 'ADMIN' ? '/admin' : user.role === 'AUDITOR' ? '/auditor' : '/dashboard');
    } catch (err) {
      setError(extractApiErrorMessage(err, 'Failed to activate staff account. Check token and email.'));
    } finally {
      setSubmitting(false);
    }
  };

  return (
    <section className="card form-card">
      <h1>Activate Staff Account</h1>
      <p className="subtitle" style={{ marginBottom: '1rem' }}>
        Complete onboarding for a provisioned Administrator or Independent Auditor invitation by setting a
        personal password.
      </p>

      <form className="form-stack" onSubmit={handleSubmit}>
        <label className="field">
          <span>Invited Work Email</span>
          <input
            type="email"
            value={email}
            onChange={(e) => setEmail(e.target.value)}
            required
            placeholder="auditor@solvexa.internal"
          />
        </label>

        <label className="field">
          <span>One-Time Invitation Token</span>
          <input
            type="text"
            value={invitationToken}
            onChange={(e) => setInvitationToken(e.target.value)}
            required
            placeholder="Paste token from administrator"
          />
        </label>

        <label className="field">
          <span>New Password</span>
          <input
            type="password"
            value={password}
            onChange={(e) => setPassword(e.target.value)}
            required
            minLength={8}
            maxLength={72}
            placeholder="Minimum 8 characters"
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
            placeholder="Re-enter new password"
          />
        </label>

        {error && <AlertBanner tone="danger">{error}</AlertBanner>}

        <button type="submit" className="btn-primary" disabled={submitting}>
          {submitting ? 'Activating...' : 'Activate & Sign In'}
        </button>
      </form>

      <p className="helper-text">
        Already active? <Link to="/login">Sign in</Link>
      </p>
    </section>
  );
}
