import type { ReactNode } from 'react';

interface EmptyStateProps {
  title: string;
  description: string;
  action?: ReactNode;
}

export function EmptyState({ title, description, action }: EmptyStateProps) {
  return (
    <div className="empty-state">
      <h3 style={{ marginBottom: '0.35rem' }}>{title}</h3>
      <p className="subtitle" style={{ marginBottom: action ? '0.85rem' : 0 }}>
        {description}
      </p>
      {action}
    </div>
  );
}
