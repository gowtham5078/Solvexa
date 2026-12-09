import { BrowserRouter, Route, Routes } from 'react-router-dom';
import { Layout } from '../components/Layout';
import { ProtectedRoute } from '../components/ProtectedRoute';
import { AuthProvider } from '../context/AuthContext';
import { ToastProvider } from '../context/ToastContext';
import { AccountDetailsPage } from '../pages/AccountDetailsPage';
import { ActivateStaffPage } from '../pages/ActivateStaffPage';
import { AdminDashboardPage } from '../pages/AdminDashboardPage';
import { AuditorDashboardPage } from '../pages/AuditorDashboardPage';
import { CustomerDashboardPage } from '../pages/CustomerDashboardPage';
import { DepositPage } from '../pages/DepositPage';
import { ForbiddenPage } from '../pages/ForbiddenPage';
import { HomePage } from '../pages/HomePage';
import { LoginPage } from '../pages/LoginPage';
import { NotFoundPage } from '../pages/NotFoundPage';
import { ProfileSecurityPage } from '../pages/ProfileSecurityPage';
import { ProofVerificationPage } from '../pages/ProofVerificationPage';
import { RegisterPage } from '../pages/RegisterPage';
import { SnapshotDetailsPage } from '../pages/SnapshotDetailsPage';
import { StatementsPage } from '../pages/StatementsPage';
import { TransactionHistoryPage } from '../pages/TransactionHistoryPage';
import { TransferPage } from '../pages/TransferPage';
import { WithdrawalPage } from '../pages/WithdrawalPage';

export function AppRouter() {
  return (
    <BrowserRouter>
      <ToastProvider>
        <AuthProvider>
          <Layout>
            <Routes>
              <Route path="/" element={<HomePage />} />
              <Route path="/login" element={<LoginPage />} />
              <Route path="/register" element={<RegisterPage />} />
              <Route path="/activate" element={<ActivateStaffPage />} />
              <Route path="/forbidden" element={<ForbiddenPage />} />

              <Route
                path="/dashboard"
                element={
                  <ProtectedRoute allowedRoles={['CUSTOMER', 'ADMIN']}>
                    <CustomerDashboardPage />
                  </ProtectedRoute>
                }
              />
              <Route
                path="/accounts/:accountId"
                element={
                  <ProtectedRoute allowedRoles={['CUSTOMER', 'ADMIN']}>
                    <AccountDetailsPage />
                  </ProtectedRoute>
                }
              />
              <Route
                path="/deposit"
                element={
                  <ProtectedRoute allowedRoles={['CUSTOMER', 'ADMIN']}>
                    <DepositPage />
                  </ProtectedRoute>
                }
              />
              <Route
                path="/withdraw"
                element={
                  <ProtectedRoute allowedRoles={['CUSTOMER', 'ADMIN']}>
                    <WithdrawalPage />
                  </ProtectedRoute>
                }
              />
              <Route
                path="/transfer"
                element={
                  <ProtectedRoute allowedRoles={['CUSTOMER', 'ADMIN']}>
                    <TransferPage />
                  </ProtectedRoute>
                }
              />
              <Route
                path="/transactions"
                element={
                  <ProtectedRoute allowedRoles={['CUSTOMER', 'ADMIN']}>
                    <TransactionHistoryPage />
                  </ProtectedRoute>
                }
              />
              <Route
                path="/statements"
                element={
                  <ProtectedRoute allowedRoles={['CUSTOMER', 'ADMIN']}>
                    <StatementsPage />
                  </ProtectedRoute>
                }
              />

              <Route
                path="/admin"
                element={
                  <ProtectedRoute allowedRoles={['ADMIN']}>
                    <AdminDashboardPage section="overview" />
                  </ProtectedRoute>
                }
              />
              <Route
                path="/admin/customers"
                element={
                  <ProtectedRoute allowedRoles={['ADMIN']}>
                    <AdminDashboardPage section="customers" />
                  </ProtectedRoute>
                }
              />
              <Route
                path="/admin/accounts"
                element={
                  <ProtectedRoute allowedRoles={['ADMIN']}>
                    <AdminDashboardPage section="accounts" />
                  </ProtectedRoute>
                }
              />
              <Route
                path="/admin/ledger"
                element={
                  <ProtectedRoute allowedRoles={['ADMIN']}>
                    <AdminDashboardPage section="ledger" />
                  </ProtectedRoute>
                }
              />
              <Route
                path="/admin/transactions"
                element={
                  <ProtectedRoute allowedRoles={['ADMIN']}>
                    <AdminDashboardPage section="transactions" />
                  </ProtectedRoute>
                }
              />
              <Route
                path="/admin/solvency"
                element={
                  <ProtectedRoute allowedRoles={['ADMIN']}>
                    <AdminDashboardPage section="solvency" />
                  </ProtectedRoute>
                }
              />
              <Route
                path="/admin/audit"
                element={
                  <ProtectedRoute allowedRoles={['ADMIN']}>
                    <AdminDashboardPage section="audit" />
                  </ProtectedRoute>
                }
              />
              <Route
                path="/admin/health"
                element={
                  <ProtectedRoute allowedRoles={['ADMIN']}>
                    <AdminDashboardPage section="health" />
                  </ProtectedRoute>
                }
              />
              <Route
                path="/admin/settings"
                element={
                  <ProtectedRoute allowedRoles={['ADMIN']}>
                    <AdminDashboardPage section="settings" />
                  </ProtectedRoute>
                }
              />

              <Route
                path="/auditor"
                element={
                  <ProtectedRoute allowedRoles={['AUDITOR']}>
                    <AuditorDashboardPage section="overview" />
                  </ProtectedRoute>
                }
              />
              <Route
                path="/auditor/reports"
                element={
                  <ProtectedRoute allowedRoles={['AUDITOR']}>
                    <AuditorDashboardPage section="reports" />
                  </ProtectedRoute>
                }
              />
              <Route
                path="/auditor/snapshots"
                element={
                  <ProtectedRoute allowedRoles={['AUDITOR']}>
                    <AuditorDashboardPage section="snapshots" />
                  </ProtectedRoute>
                }
              />
              <Route
                path="/auditor/merkle"
                element={
                  <ProtectedRoute allowedRoles={['AUDITOR']}>
                    <AuditorDashboardPage section="merkle" />
                  </ProtectedRoute>
                }
              />
              <Route
                path="/auditor/attestations"
                element={
                  <ProtectedRoute allowedRoles={['AUDITOR']}>
                    <AuditorDashboardPage section="attestations" />
                  </ProtectedRoute>
                }
              />
              <Route
                path="/auditor/evidence"
                element={
                  <ProtectedRoute allowedRoles={['AUDITOR']}>
                    <AuditorDashboardPage section="evidence" />
                  </ProtectedRoute>
                }
              />
              <Route
                path="/auditor/history"
                element={
                  <ProtectedRoute allowedRoles={['AUDITOR']}>
                    <AuditorDashboardPage section="history" />
                  </ProtectedRoute>
                }
              />
              <Route
                path="/snapshots/:snapshotId"
                element={
                  <ProtectedRoute allowedRoles={['ADMIN', 'AUDITOR']}>
                    <SnapshotDetailsPage />
                  </ProtectedRoute>
                }
              />
              <Route
                path="/profile"
                element={
                  <ProtectedRoute>
                    <ProfileSecurityPage />
                  </ProtectedRoute>
                }
              />
              <Route path="/verify" element={<ProofVerificationPage />} />
              <Route path="*" element={<NotFoundPage />} />
            </Routes>
          </Layout>
        </AuthProvider>
      </ToastProvider>
    </BrowserRouter>
  );
}
