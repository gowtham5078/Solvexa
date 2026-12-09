import { Link, useNavigate } from 'react-router-dom';
import { useAuth } from '../context/AuthContext';
import { StatusBadge } from './StatusBadge';

interface NavbarProps {
  onToggleSidebar?: () => void;
}

export function Navbar({ onToggleSidebar }: NavbarProps) {
  const { user, logout } = useAuth();
  const navigate = useNavigate();

  const handleLogout = async () => {
    await logout();
    navigate('/login');
  };

  return (
    <header className="app-header">
      <div className="header-left">
        {user && onToggleSidebar && (
          <button
            type="button"
            className="menu-toggle"
            onClick={onToggleSidebar}
            aria-label="Toggle workspace navigation"
          >
            Menu
          </button>
        )}
        <div className="brand-group">
          <Link to="/" className="brand-group" style={{ textDecoration: 'none' }}>
            <span className="brand-mark">SV</span>
            <span className="brand">Solvexa</span>
          </Link>
          <span className="brand-tag">VeriLedger ZK Solvency Platform</span>
        </div>
      </div>

      <nav className="nav-links" aria-label="Top navigation">
        <Link to="/">Platform</Link>
        {!user && (
          <>
            <Link to="/verify">Verify Solvency</Link>
            <Link to="/activate">Activate Staff</Link>
            <Link to="/login">Sign In</Link>
            <Link to="/register">Register</Link>
          </>
        )}
        {user && (
          <div className="user-controls">
            <StatusBadge status={user.role} />
            <span className="user-name-label">{user.name}</span>
            <Link to="/profile" style={{ color: '#cbd5e1', fontSize: '0.84rem' }}>
              Profile
            </Link>
            <button type="button" className="nav-button" onClick={handleLogout}>
              Logout
            </button>
          </div>
        )}
      </nav>
    </header>
  );
}
