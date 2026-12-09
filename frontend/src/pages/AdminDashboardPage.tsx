import { useNavigate } from 'react-router-dom';
import { AdminAccountsPanel } from './admin/AdminAccountsPanel';
import { AdminAuditPanel } from './admin/AdminAuditPanel';
import { AdminHealthPanel } from './admin/AdminHealthPanel';
import { AdminLedgerPanel } from './admin/AdminLedgerPanel';
import { AdminOverviewPanel } from './admin/AdminOverviewPanel';
import { AdminSettingsPanel } from './admin/AdminSettingsPanel';
import { AdminSolvencyPanel } from './admin/AdminSolvencyPanel';
import { AdminTransactionsPanel } from './admin/AdminTransactionsPanel';
import { AdminUsersPanel } from './admin/AdminUsersPanel';

export type AdminSection =
  | 'overview'
  | 'customers'
  | 'accounts'
  | 'ledger'
  | 'transactions'
  | 'solvency'
  | 'audit'
  | 'health'
  | 'settings';

const ADMIN_TABS: Array<{ key: AdminSection; label: string; path: string }> = [
  { key: 'overview', label: 'Overview', path: '/admin' },
  { key: 'customers', label: 'Users & Provisioning', path: '/admin/customers' },
  { key: 'accounts', label: 'Accounts', path: '/admin/accounts' },
  { key: 'ledger', label: 'Ledger & Reversals', path: '/admin/ledger' },
  { key: 'transactions', label: 'Transactions', path: '/admin/transactions' },
  { key: 'solvency', label: 'Solvency & Proofs', path: '/admin/solvency' },
  { key: 'audit', label: 'Audit Trail', path: '/admin/audit' },
  { key: 'health', label: 'System Health', path: '/admin/health' },
  { key: 'settings', label: 'Governance Settings', path: '/admin/settings' },
];

export function AdminDashboardPage({ section = 'overview' }: { section?: AdminSection }) {
  const navigate = useNavigate();

  return (
    <div className="page-stack">
      <section className="page-header">
        <div>
          <h1>Admin Operations Console</h1>
          <p className="subtitle">
            Manage platform governance, customer custody accounts, double-entry ledger, solvency proofs,
            and infrastructure telemetry.
          </p>
        </div>
      </section>

      <nav className="tabs-bar" aria-label="Admin console sections">
        {ADMIN_TABS.map((tab) => (
          <button
            key={tab.key}
            type="button"
            className={`tab-btn${section === tab.key ? ' active' : ''}`}
            onClick={() => navigate(tab.path)}
          >
            {tab.label}
          </button>
        ))}
      </nav>

      {section === 'overview' && <AdminOverviewPanel />}
      {section === 'customers' && <AdminUsersPanel />}
      {section === 'accounts' && <AdminAccountsPanel />}
      {section === 'ledger' && <AdminLedgerPanel />}
      {section === 'transactions' && <AdminTransactionsPanel />}
      {section === 'solvency' && <AdminSolvencyPanel />}
      {section === 'audit' && <AdminAuditPanel />}
      {section === 'health' && <AdminHealthPanel />}
      {section === 'settings' && <AdminSettingsPanel />}
    </div>
  );
}
