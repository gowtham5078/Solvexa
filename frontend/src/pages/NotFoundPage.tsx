import { Link } from 'react-router-dom';

export function NotFoundPage() {
  return (
    <section className="card form-card">
      <h1>404 — Page Not Found</h1>
      <p className="subtitle" style={{ marginBottom: '1rem' }}>
        The requested route does not exist inside this Solvexa workspace.
      </p>
      <Link to="/" className="button-link">
        Return Home
      </Link>
    </section>
  );
}
