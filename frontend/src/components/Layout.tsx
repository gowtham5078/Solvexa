import type { ReactNode } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import { useAuth } from '../context/AuthContext';

interface LayoutProps {
  children: ReactNode;
}

export function Layout({ children }: LayoutProps) {
  const { user, logout } = useAuth();
  const navigate = useNavigate();

  const handleLogout = () => {
    logout();
    navigate('/login');
  };

  return (
    <div className="app-shell">
      <header className="app-header">
        <Link to="/" className="brand">
          VeriLedger
        </Link>
        <nav className="nav-links">
          <Link to="/">Overview</Link>
          {!user && (
            <>
              <Link to="/login">Login</Link>
              <Link to="/register">Register</Link>
            </>
          )}
          {user && (user.role === 'CUSTOMER' || user.role === 'ADMIN') && (
            <>
              <Link to="/dashboard">Dashboard</Link>
              <Link to="/deposit">Deposit</Link>
              <Link to="/withdraw">Withdraw</Link>
              <Link to="/transfer">Transfer</Link>
              <Link to="/transactions">History</Link>
            </>
          )}
          {user && user.role === 'ADMIN' && <Link to="/admin">Admin</Link>}
          {user && (
            <button type="button" className="nav-button" onClick={handleLogout}>
              Logout ({user.name})
            </button>
          )}
        </nav>
      </header>
      <main className="app-main">{children}</main>
    </div>
  );
}
