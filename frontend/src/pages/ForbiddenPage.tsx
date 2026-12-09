import { Link } from 'react-router-dom';
import { useAuth } from '../context/AuthContext';

export function ForbiddenPage() {
  const { user } = useAuth();
  const homePath =
    user?.role === 'ADMIN' ? '/admin' : user?.role === 'AUDITOR' ? '/auditor' : '/dashboard';

  return (
    <section className="card form-card">
      <h1>403 — Access Restricted</h1>
      <p className="subtitle" style={{ marginBottom: '1rem' }}>
        Your current role ({user?.role ?? 'Guest'}) does not have permission to access this workspace view.
      </p>
      <div className="action-row">
        <Link to={user ? homePath : '/login'} className="button-link">
          {user ? 'Return to My Workspace' : 'Sign In'}
        </Link>
        <Link to="/" className="button-secondary">
          Platform Overview
        </Link>
      </div>
    </section>
  );
}
