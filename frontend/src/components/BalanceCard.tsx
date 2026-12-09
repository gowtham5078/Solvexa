import type { ReactNode } from 'react';
import { StatusBadge } from './StatusBadge';

interface BalanceCardProps {
  title: string;
  value: string;
  subtitle?: string;
  status?: string;
  statusLabel?: string;
  footer?: ReactNode;
}

export function BalanceCard({
  title,
  value,
  subtitle,
  status,
  statusLabel,
  footer,
}: BalanceCardProps) {
  return (
    <div className="kpi-card">
      <div className="kpi-top">
        <span className="kpi-title">{title}</span>
        {status && <StatusBadge status={status} label={statusLabel} />}
      </div>
      <div className="kpi-value">{value}</div>
      {subtitle && <p className="kpi-subtitle">{subtitle}</p>}
      {footer && <div className="kpi-footer">{footer}</div>}
    </div>
  );
}
