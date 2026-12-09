import { useState, type ReactNode } from 'react';
import { Link } from 'react-router-dom';
import { useAuth } from '../context/AuthContext';
import { AlertBanner } from './AlertBanner';
import { Navbar } from './Navbar';
import { Sidebar } from './Sidebar';

interface LayoutProps {
  children: ReactNode;
}

export function Layout({ children }: LayoutProps) {
  const { user } = useAuth();
  const [sidebarOpen, setSidebarOpen] = useState(false);

  return (
    <div className="app-shell">
      <Navbar onToggleSidebar={() => setSidebarOpen((prev) => !prev)} />
      <div className="app-body">
        <Sidebar open={sidebarOpen} onClose={() => setSidebarOpen(false)} />
        <main className="app-main">
          {user?.mustChangePassword && (
            <div style={{ marginBottom: '1rem' }}>
              <AlertBanner tone="warn" title="Password update recommended">
                Your account was provisioned with a temporary password.{' '}
                <Link to="/profile">Update your password in Profile & Security</Link>.
              </AlertBanner>
            </div>
          )}
          {children}
        </main>
      </div>
    </div>
  );
}
