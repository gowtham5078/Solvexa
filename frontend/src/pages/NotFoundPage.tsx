import { Link } from 'react-router-dom';

export function NotFoundPage() {
  return (
    <section className="card">
      <h1>Page Not Found</h1>
      <p className="subtitle">The requested route does not exist.</p>
      <Link to="/" className="button-link">
        Return to Overview
      </Link>
    </section>
  );
}
