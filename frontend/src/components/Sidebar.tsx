import { NavLink } from 'react-router-dom';
import { useAuth } from '../context/AuthContext';

interface SidebarProps {
  open?: boolean;
  onClose?: () => void;
}

export function Sidebar({ open = false, onClose }: SidebarProps) {
  const { user } = useAuth();
  if (!user) {
    return null;
  }

  const closeOnNavigate = () => {
    if (onClose) onClose();
  };

  return (
    <>
      {open && <div className="sidebar-backdrop" onClick={closeOnNavigate} aria-hidden="true" />}
      <aside
        className={`app-sidebar${open ? ' open' : ''}`}
        aria-label="Workspace navigation"
      >
        {(user.role === 'CUSTOMER' || user.role === 'ADMIN') && (
          <div className="sidebar-section">
            <p className="sidebar-heading">Customer Portal</p>
            <NavLink to="/dashboard" end className="sidebar-link" onClick={closeOnNavigate}>
              Overview & Accounts
            </NavLink>
            <NavLink to="/deposit" className="sidebar-link" onClick={closeOnNavigate}>
              Deposit Funds
            </NavLink>
            <NavLink to="/withdraw" className="sidebar-link" onClick={closeOnNavigate}>
              Withdraw Funds
            </NavLink>
            <NavLink to="/transfer" className="sidebar-link" onClick={closeOnNavigate}>
              Internal Transfer
            </NavLink>
            <NavLink to="/transactions" className="sidebar-link" onClick={closeOnNavigate}>
              Transaction History
            </NavLink>
            <NavLink to="/statements" className="sidebar-link" onClick={closeOnNavigate}>
              Account Statements
            </NavLink>
          </div>
        )}

        {user.role === 'ADMIN' && (
          <div className="sidebar-section">
            <p className="sidebar-heading">Admin Console</p>
            <NavLink to="/admin" end className="sidebar-link" onClick={closeOnNavigate}>
              Operations Overview
            </NavLink>
            <NavLink to="/admin/customers" className="sidebar-link" onClick={closeOnNavigate}>
              Users & Provisioning
            </NavLink>
            <NavLink to="/admin/accounts" className="sidebar-link" onClick={closeOnNavigate}>
              Account Management
            </NavLink>
            <NavLink to="/admin/ledger" className="sidebar-link" onClick={closeOnNavigate}>
              Ledger & Reversals
            </NavLink>
            <NavLink to="/admin/transactions" className="sidebar-link" onClick={closeOnNavigate}>
              All Transactions
            </NavLink>
            <NavLink to="/admin/solvency" className="sidebar-link" onClick={closeOnNavigate}>
              Solvency & Proofs
            </NavLink>
            <NavLink to="/admin/audit" className="sidebar-link" onClick={closeOnNavigate}>
              Audit Trail
            </NavLink>
            <NavLink to="/admin/health" className="sidebar-link" onClick={closeOnNavigate}>
              System Health
            </NavLink>
            <NavLink to="/admin/settings" className="sidebar-link" onClick={closeOnNavigate}>
              Governance Settings
            </NavLink>
          </div>
        )}

        {user.role === 'AUDITOR' && (
          <div className="sidebar-section">
            <p className="sidebar-heading">Auditor Workspace</p>
            <NavLink to="/auditor" end className="sidebar-link" onClick={closeOnNavigate}>
              Audit Overview
            </NavLink>
            <NavLink to="/auditor/reports" className="sidebar-link" onClick={closeOnNavigate}>
              Solvency Reports
            </NavLink>
            <NavLink to="/auditor/snapshots" className="sidebar-link" onClick={closeOnNavigate}>
              Solvency &amp; Snapshots
            </NavLink>
            <NavLink to="/auditor/merkle" className="sidebar-link" onClick={closeOnNavigate}>
              Merkle Tree Explorer
            </NavLink>
            <NavLink to="/auditor/attestations" className="sidebar-link" onClick={closeOnNavigate}>
              Bank Attestations
            </NavLink>
            <NavLink to="/auditor/evidence" className="sidebar-link" onClick={closeOnNavigate}>
              Evidence Repository
            </NavLink>
            <NavLink to="/auditor/history" className="sidebar-link" onClick={closeOnNavigate}>
              Verification History
            </NavLink>
          </div>
        )}

        <div className="sidebar-section">
          <p className="sidebar-heading">Assurance & Security</p>
          <NavLink to="/verify" className="sidebar-link" onClick={closeOnNavigate}>
            ZK Proof Verifier
          </NavLink>
          <NavLink to="/profile" className="sidebar-link" onClick={closeOnNavigate}>
            Profile & Security
          </NavLink>
        </div>

        <div className="sidebar-footer">
          <strong>Cryptographic Solvency</strong>
          <div>Double-entry ledger · Poseidon MST · Ed25519 · Groth16</div>
        </div>
      </aside>
    </>
  );
}
