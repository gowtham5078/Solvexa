import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import { MemoryRouter, Route, Routes } from 'react-router-dom';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { MerkleTreeExplorer } from '../components/MerkleTreeExplorer';
import { ProtectedRoute } from '../components/ProtectedRoute';
import { ToastProvider } from '../context/ToastContext';
import { ActivateStaffPage } from '../pages/ActivateStaffPage';
import { AuditorDashboardPage } from '../pages/AuditorDashboardPage';
import { CustomerDashboardPage } from '../pages/CustomerDashboardPage';
import { RegisterPage } from '../pages/RegisterPage';

const mockUseAuth = vi.fn();

vi.mock('../context/AuthContext', () => ({
  useAuth: () => mockUseAuth(),
}));

const mockFetchMyAccounts = vi.fn();
const mockFetchAccountBalance = vi.fn();
const mockFetchCustomerSummary = vi.fn();
const mockFetchMyTransactionsPaged = vi.fn();
const mockFetchPublishedProofs = vi.fn();
const mockFetchMerkleTreeStructure = vi.fn();
const mockFetchMyAssignments = vi.fn();
const mockFetchSnapshots = vi.fn();
const mockFetchExternalAnchors = vi.fn();
const mockFetchAuditCheckpoints = vi.fn();
const mockFetchTrustedBankKeys = vi.fn();
const mockFetchMerkleTree = vi.fn();
const mockFetchSnapshotAttestations = vi.fn();
const mockFetchProofsForSnapshot = vi.fn();

vi.mock('../api/client', async () => {
  const actual = await vi.importActual<typeof import('../api/client')>('../api/client');
  return {
    ...actual,
    fetchMyAccounts: () => mockFetchMyAccounts(),
    fetchAccountBalance: (id: string) => mockFetchAccountBalance(id),
    fetchCustomerSummary: () => mockFetchCustomerSummary(),
    fetchMyTransactionsPaged: () => mockFetchMyTransactionsPaged(),
    fetchPublishedProofs: () => mockFetchPublishedProofs(),
    fetchMerkleTreeStructure: (id: string) => mockFetchMerkleTreeStructure(id),
    fetchMyAssignments: () => mockFetchMyAssignments(),
    fetchSnapshots: (c?: string) => mockFetchSnapshots(c),
    fetchExternalAnchors: () => mockFetchExternalAnchors(),
    fetchAuditCheckpoints: () => mockFetchAuditCheckpoints(),
    fetchTrustedBankKeys: () => mockFetchTrustedBankKeys(),
    fetchMerkleTree: (id: string) => mockFetchMerkleTree(id),
    fetchSnapshotAttestations: (id: string) => mockFetchSnapshotAttestations(id),
    fetchProofsForSnapshot: (id: string) => mockFetchProofsForSnapshot(id),
  };
});

describe('Solvexa Overhaul UI Workflows & RBAC', () => {
  beforeEach(() => {
    vi.clearAllMocks();
    mockUseAuth.mockReturnValue({
      user: null,
      token: null,
      loading: false,
      login: vi.fn(),
      register: vi.fn(),
      activateStaff: vi.fn(),
      refreshProfile: vi.fn(),
      logout: vi.fn(),
    });
  });

  it('RegisterPage enforces confirmPassword match and exposes no role selector', async () => {
    render(
      <MemoryRouter>
        <ToastProvider>
          <RegisterPage />
        </ToastProvider>
      </MemoryRouter>,
    );

    expect(screen.queryByRole('combobox')).toBeNull();

    fireEvent.change(screen.getByPlaceholderText('Asha Rao'), { target: { value: 'Asha Rao' } });
    fireEvent.change(screen.getByPlaceholderText('asha@example.com'), { target: { value: 'asha@test.com' } });
    fireEvent.change(screen.getByPlaceholderText('Minimum 8 characters'), { target: { value: 'StrongPass123!' } });
    fireEvent.change(screen.getByPlaceholderText('Re-enter password'), { target: { value: 'MismatchPass123!' } });
    fireEvent.click(screen.getByRole('button', { name: /Register Customer Account/i }));

    expect(await screen.findByText(/Password and confirmation password must match/i)).toBeInTheDocument();
  });

  it('ActivateStaffPage prefills email and token from query string', () => {
    render(
      <MemoryRouter initialEntries={['/activate?email=audit@solvexa.io&token=tok-123']}>
        <ToastProvider>
          <ActivateStaffPage />
        </ToastProvider>
      </MemoryRouter>,
    );

    expect(screen.getByDisplayValue('audit@solvexa.io')).toBeInTheDocument();
    expect(screen.getByDisplayValue('tok-123')).toBeInTheDocument();
  });

  it('CustomerDashboardPage displays summary KPIs and active accounts', async () => {
    mockUseAuth.mockReturnValue({
      user: {
        id: 'u1',
        name: 'Asha',
        email: 'asha@test.com',
        role: 'CUSTOMER',
        createdAt: '2026-01-01T00:00:00Z',
      },
      token: 'jwt',
      loading: false,
      login: vi.fn(),
      register: vi.fn(),
      activateStaff: vi.fn(),
      refreshProfile: vi.fn(),
      logout: vi.fn(),
    });
    mockFetchMyAccounts.mockResolvedValue([
      {
        id: 'acc-1',
        accountNumber: 'VL100000000001',
        currency: 'INR',
        status: 'ACTIVE',
        userId: 'u1',
        ownerName: 'Asha',
        ownerEmail: 'asha@test.com',
        ledgerAccountId: 'la-1',
        createdAt: '2026-01-01T00:00:00Z',
      },
    ]);
    mockFetchAccountBalance.mockResolvedValue({
      accountId: 'acc-1',
      accountNumber: 'VL100000000001',
      ledgerAccountId: 'la-1',
      currency: 'INR',
      balanceMinor: 500000,
      totalCreditsMinor: 500000,
      totalDebitsMinor: 0,
      calculatedAt: '2026-01-02T00:00:00Z',
    });
    mockFetchCustomerSummary.mockResolvedValue({
      totalBalanceMinor: 500000,
      activeAccountCount: 1,
      totalAccountCount: 1,
      totalTransactionCount: 1,
      monthlyDepositsMinor: 500000,
      monthlyWithdrawalsMinor: 0,
      monthlyBuckets: [
        {
          month: '2026-01',
          depositsMinor: 500000,
          withdrawalsMinor: 0,
          transfersInMinor: 0,
          transfersOutMinor: 0,
        },
      ],
    });
    mockFetchMyTransactionsPaged.mockResolvedValue({
      content: [],
      page: 0,
      size: 5,
      totalElements: 0,
      totalPages: 0,
      first: true,
      last: true,
    });
    mockFetchPublishedProofs.mockResolvedValue([]);

    render(
      <MemoryRouter>
        <ToastProvider>
          <CustomerDashboardPage />
        </ToastProvider>
      </MemoryRouter>,
    );

    await waitFor(() => {
      expect(screen.getByText('VL100000000001')).toBeInTheDocument();
      expect(screen.getAllByText('₹5,000.00').length).toBeGreaterThan(0);
    });
  });

  it('MerkleTreeExplorer displays redacted leaf balances while showing root liability sum', async () => {
    mockFetchMerkleTreeStructure.mockResolvedValue({
      tree: {
        id: 'tree-1',
        snapshotId: 'snap-1',
        rootHash: '1234567890abcdef',
        rootSumMinor: 900000,
        leafCount: 2,
        customerCount: 2,
        treeDepth: 1,
        hashAlgorithm: 'POSEIDON',
        anchorMatch: true,
        createdBy: 'admin-1',
        createdAt: '2026-01-01T00:00:00Z',
      },
      leafSumsRedacted: true,
      nodes: [
        {
          id: 'root',
          level: 1,
          index: 0,
          nodeHash: 'root-hash-1234567890',
          nodeSumMinor: 900000,
          sumRedacted: false,
          leftChildId: 'leaf-0',
          rightChildId: 'leaf-1',
          emptyLeaf: false,
        },
        {
          id: 'leaf-0',
          level: 0,
          index: 0,
          nodeHash: 'leaf0-hash-1234567890',
          nodeSumMinor: null,
          sumRedacted: true,
          leftChildId: null,
          rightChildId: null,
          emptyLeaf: false,
        },
      ],
    });

    render(<MerkleTreeExplorer snapshotId="snap-1" />);

    await waitFor(() => {
      expect(screen.getByText('REDACTED')).toBeInTheDocument();
      expect(screen.getAllByText('₹9,000.00').length).toBeGreaterThan(0);
    });
  });

  it('AuditorDashboardPage shows privacy-preserving solvency workspace without raw customer balances', async () => {
    mockUseAuth.mockReturnValue({
      user: {
        id: 'aud-1',
        name: 'Audit Lead',
        email: 'audit@solvexa.io',
        role: 'AUDITOR',
        createdAt: '2026-01-01T00:00:00Z',
      },
      token: 'jwt',
      loading: false,
      login: vi.fn(),
      register: vi.fn(),
      activateStaff: vi.fn(),
      refreshProfile: vi.fn(),
      logout: vi.fn(),
    });
    mockFetchMyAssignments.mockResolvedValue([]);
    mockFetchSnapshots.mockResolvedValue([]);
    mockFetchExternalAnchors.mockResolvedValue([]);
    mockFetchAuditCheckpoints.mockResolvedValue([]);
    mockFetchTrustedBankKeys.mockResolvedValue([]);

    render(
      <MemoryRouter>
        <ToastProvider>
          <AuditorDashboardPage section="overview" />
        </ToastProvider>
      </MemoryRouter>,
    );

    await waitFor(() => {
      expect(screen.getByText(/Zero-Knowledge Customer Privacy Enforced/i)).toBeInTheDocument();
      expect(screen.getByText(/Independent Auditor Workspace/i)).toBeInTheDocument();
    });
  });

  it('ProtectedRoute blocks CUSTOMER from /admin routes', () => {
    mockUseAuth.mockReturnValue({
      user: {
        id: 'c1',
        name: 'Customer',
        email: 'c@test.com',
        role: 'CUSTOMER',
        createdAt: '2026-01-01T00:00:00Z',
      },
      token: 'jwt',
      loading: false,
      login: vi.fn(),
      register: vi.fn(),
      activateStaff: vi.fn(),
      refreshProfile: vi.fn(),
      logout: vi.fn(),
    });

    render(
      <MemoryRouter initialEntries={['/admin']}>
        <Routes>
          <Route
            path="/admin"
            element={
              <ProtectedRoute allowedRoles={['ADMIN']}>
                <div>Admin Secret</div>
              </ProtectedRoute>
            }
          />
          <Route path="/dashboard" element={<div>Customer Home</div>} />
        </Routes>
      </MemoryRouter>,
    );

    expect(screen.getByText('Customer Home')).toBeInTheDocument();
  });

  it('ConfirmDialog resets audit reason on reopen and DataTable sorts columns cleanly', async () => {
    const { ConfirmDialog } = await import('../components/Modal');
    const { DataTable } = await import('../components/DataTable');

    const onConfirm = vi.fn();
    const onCancel = vi.fn();
    const { rerender } = render(
      <ConfirmDialog
        open
        title="Revoke Key"
        message="Confirm key revocation"
        requireReason
        onCancel={onCancel}
        onConfirm={onConfirm}
      />,
    );

    const textarea = screen.getByPlaceholderText(/Enter reason/i) as HTMLTextAreaElement;
    fireEvent.change(textarea, { target: { value: 'Rotated HSM key' } });
    expect(textarea.value).toBe('Rotated HSM key');

    rerender(
      <ConfirmDialog
        open={false}
        title="Revoke Key"
        message="Confirm key revocation"
        requireReason
        onCancel={onCancel}
        onConfirm={onConfirm}
      />,
    );
    rerender(
      <ConfirmDialog
        open
        title="Revoke Key"
        message="Confirm key revocation"
        requireReason
        onCancel={onCancel}
        onConfirm={onConfirm}
      />,
    );
    expect((screen.getByPlaceholderText(/Enter reason/i) as HTMLTextAreaElement).value).toBe('');

    const rows = [
      { id: '1', name: 'Beta', amount: 200 },
      { id: '2', name: 'Alpha', amount: 500 },
    ];
    render(
      <DataTable
        rows={rows}
        rowKey={(r) => r.id}
        columns={[
          { key: 'name', header: 'Name', sortValue: (r) => r.name, render: (r) => r.name },
          { key: 'amount', header: 'Amount', sortValue: (r) => r.amount, render: (r) => r.amount },
        ]}
      />,
    );
    fireEvent.click(screen.getByRole('button', { name: 'Name' }));
    const cells = screen.getAllByRole('cell');
    expect(cells[0]).toHaveTextContent('Alpha');
  });
});
