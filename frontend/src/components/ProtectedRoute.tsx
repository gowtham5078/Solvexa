import type { ReactNode } from 'react';
import { Navigate } from 'react-router-dom';
import { useAuth } from '../context/AuthContext';
import type { Role } from '../types/api';
import { LoadingSkeleton } from './LoadingSkeleton';

interface ProtectedRouteProps {
  children: ReactNode;
  allowedRoles?: Role[];
}

export function ProtectedRoute({ children, allowedRoles }: ProtectedRouteProps) {
  const { user, loading } = useAuth();

  if (loading) {
    return (
      <section className="card">
        <p className="subtitle" style={{ marginBottom: '0.75rem' }}>
          Verifying session...
        </p>
        <LoadingSkeleton rows={3} />
      </section>
    );
  }

  if (!user) {
    return <Navigate to="/login" replace />;
  }

  if (allowedRoles && !allowedRoles.includes(user.role)) {
    const fallback =
      user.role === 'ADMIN' ? '/admin' : user.role === 'AUDITOR' ? '/auditor' : '/dashboard';
    return <Navigate to={fallback} replace />;
  }

  return <>{children}</>;
}
