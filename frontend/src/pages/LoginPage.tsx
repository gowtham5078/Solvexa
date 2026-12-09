import { useState, type FormEvent } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import { extractApiErrorMessage } from '../api/client';
import { AlertBanner } from '../components/AlertBanner';
import { useAuth } from '../context/AuthContext';
import { useToast } from '../context/ToastContext';

export function LoginPage() {
  const { login } = useAuth();
  const { showToast } = useToast();
  const navigate = useNavigate();

  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [error, setError] = useState<string | null>(null);
  const [submitting, setSubmitting] = useState(false);

  const handleSubmit = async (event: FormEvent) => {
    event.preventDefault();
    setError(null);
    setSubmitting(true);

    try {
      const loggedInUser = await login(email.trim(), password);
      showToast(`Signed in as ${loggedInUser.name}`, 'success');
      if (loggedInUser.role === 'ADMIN') {
        navigate('/admin');
      } else if (loggedInUser.role === 'AUDITOR') {
        navigate('/auditor');
      } else {
        navigate('/dashboard');
      }
    } catch (err) {
      setError(extractApiErrorMessage(err, 'Invalid credentials'));
    } finally {
      setSubmitting(false);
    }
  };

  return (
    <section className="card form-card">
      <h1>Sign In to Solvexa</h1>
      <p className="subtitle" style={{ marginBottom: '1rem' }}>
        Unified role-based access for Customers, Platform Administrators, and Independent Auditors.
      </p>

      <form className="form-stack" onSubmit={handleSubmit}>
        <label className="field">
          <span>Email Address</span>
          <input
            type="email"
            value={email}
            onChange={(e) => setEmail(e.target.value)}
            required
            autoComplete="email"
            placeholder="you@example.com"
          />
        </label>

        <label className="field">
          <span>Password</span>
          <input
            type="password"
            value={password}
            onChange={(e) => setPassword(e.target.value)}
            required
            autoComplete="current-password"
            placeholder="Enter password"
          />
        </label>

        {error && <AlertBanner tone="danger">{error}</AlertBanner>}

        <button type="submit" className="btn-primary" disabled={submitting}>
          {submitting ? 'Authenticating...' : 'Sign In'}
        </button>
      </form>

      <div style={{ marginTop: '1.1rem', borderTop: '1px solid #e2e8f0', paddingTop: '0.85rem' }}>
        <p className="helper-text">
          New customer? <Link to="/register">Open a customer account</Link>
        </p>
        <p className="helper-text">
          Invited Admin or Auditor? <Link to="/activate">Activate your staff invitation</Link>
        </p>
      </div>
    </section>
  );
}
