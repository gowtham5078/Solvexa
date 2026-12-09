import { useState, type FormEvent } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import { extractApiErrorMessage } from '../api/client';
import { AlertBanner } from '../components/AlertBanner';
import { useAuth } from '../context/AuthContext';
import { useToast } from '../context/ToastContext';

export function RegisterPage() {
  const { register } = useAuth();
  const { showToast } = useToast();
  const navigate = useNavigate();

  const [name, setName] = useState('');
  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [confirmPassword, setConfirmPassword] = useState('');
  const [error, setError] = useState<string | null>(null);
  const [submitting, setSubmitting] = useState(false);

  const handleSubmit = async (event: FormEvent) => {
    event.preventDefault();
    setError(null);

    if (password !== confirmPassword) {
      setError('Password and confirmation password must match.');
      return;
    }

    setSubmitting(true);
    try {
      await register(name.trim(), email.trim(), password, confirmPassword);
      showToast('Customer account created successfully.', 'success');
      navigate('/dashboard');
    } catch (err) {
      setError(extractApiErrorMessage(err, 'Registration failed'));
    } finally {
      setSubmitting(false);
    }
  };

  return (
    <section className="card form-card">
      <h1>Create Customer Account</h1>
      <p className="subtitle" style={{ marginBottom: '1rem' }}>
        Public self-registration opens a standard INR customer account backed by double-entry ledger custody.
        Administrator and Auditor credentials are provisioned strictly by platform invitation.
      </p>

      <form className="form-stack" onSubmit={handleSubmit}>
        <label className="field">
          <span>Full Name</span>
          <input
            type="text"
            value={name}
            onChange={(e) => setName(e.target.value)}
            required
            minLength={2}
            maxLength={100}
            autoComplete="name"
            placeholder="Asha Rao"
          />
        </label>

        <label className="field">
          <span>Email Address</span>
          <input
            type="email"
            value={email}
            onChange={(e) => setEmail(e.target.value)}
            required
            autoComplete="email"
            placeholder="asha@example.com"
          />
        </label>

        <label className="field">
          <span>Password</span>
          <input
            type="password"
            value={password}
            onChange={(e) => setPassword(e.target.value)}
            required
            minLength={8}
            maxLength={72}
            autoComplete="new-password"
            placeholder="Minimum 8 characters"
          />
        </label>

        <label className="field">
          <span>Confirm Password</span>
          <input
            type="password"
            value={confirmPassword}
            onChange={(e) => setConfirmPassword(e.target.value)}
            required
            minLength={8}
            maxLength={72}
            autoComplete="new-password"
            placeholder="Re-enter password"
          />
        </label>

        {error && <AlertBanner tone="danger">{error}</AlertBanner>}

        <button type="submit" className="btn-primary" disabled={submitting}>
          {submitting ? 'Creating account...' : 'Register Customer Account'}
        </button>
      </form>

      <p className="helper-text">
        Already registered? <Link to="/login">Sign in</Link>
      </p>
    </section>
  );
}
