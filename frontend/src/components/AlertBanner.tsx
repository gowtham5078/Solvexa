import type { ReactNode } from 'react';

interface AlertBannerProps {
  tone?: 'info' | 'success' | 'warn' | 'danger';
  title?: string;
  children: ReactNode;
  onDismiss?: () => void;
}

export function AlertBanner({ tone = 'info', title, children, onDismiss }: AlertBannerProps) {
  return (
    <div className={`alert alert-${tone}`} role={tone === 'danger' ? 'alert' : 'status'}>
      <div>
        {title && <strong style={{ display: 'block', marginBottom: 2 }}>{title}</strong>}
        <div>{children}</div>
      </div>
      {onDismiss && (
        <button type="button" className="btn-secondary btn-sm" onClick={onDismiss} aria-label="Dismiss alert">
          ×
        </button>
      )}
    </div>
  );
}
