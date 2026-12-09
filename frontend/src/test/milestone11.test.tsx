import '@testing-library/jest-dom/vitest';
import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react';
import { MemoryRouter, Route, Routes } from 'react-router-dom';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { BalanceCard } from '../components/BalanceCard';
import { ProtectedRoute } from '../components/ProtectedRoute';
import { StatusBadge } from '../components/StatusBadge';
import * as AuthContext from '../context/AuthContext';
import { ProofVerificationPage } from '../pages/ProofVerificationPage';
import * as apiClient from '../api/client';
import { formatMinorUnits, parseMajorToMinorUnits } from '../utils/currency';

afterEach(() => {
  cleanup();
  vi.restoreAllMocks();
});

describe('Milestone 11 UI Components, Security & Verification Flows', () => {
  it('formats and parses INR minor units strictly without floating-point errors', () => {
    expect(formatMinorUnits(650000, 'INR')).toBe('₹6,500.00');
    expect(parseMajorToMinorUnits('1500.50')).toBe(150050);
    expect(parseMajorToMinorUnits('-10')).toBeNull();
  });

  it('renders StatusBadge and BalanceCard cleanly with semantic state styling', () => {
    render(
      <div>
        <StatusBadge status="VERIFIED_SOLVENT" />
        <StatusBadge status="INVALID_PROOF" />
        <BalanceCard title="VL12345" value="₹4,500.00" subtitle="INR Account" status="ACTIVE" />
      </div>,
    );

    expect(screen.getByText('VERIFIED_SOLVENT')).toHaveClass('pill-success');
    expect(screen.getByText('INVALID_PROOF')).toHaveClass('pill-danger');
    expect(screen.getByText('₹4,500.00')).toBeInTheDocument();
  });

  it('enforces ProtectedRoute role isolation for CUSTOMER and AUDITOR', () => {
    vi.spyOn(AuthContext, 'useAuth').mockReturnValue({
      user: {
        id: 'aud-1',
        name: 'External Auditor',
        email: 'auditor@veriledger.test',
        role: 'AUDITOR',
        createdAt: '2026-12-06T00:00:00Z',
      },
      token: 'jwt-token',
      loading: false,
      login: vi.fn(),
      register: vi.fn(),
      logout: vi.fn(),
    });

    render(
      <MemoryRouter initialEntries={['/admin']}>
        <Routes>
          <Route
            path="/admin"
            element={
              <ProtectedRoute allowedRoles={['ADMIN']}>
                <div>Admin Secret View</div>
              </ProtectedRoute>
            }
          />
          <Route path="/auditor" element={<div>Auditor Portal Safe Landing</div>} />
        </Routes>
      </MemoryRouter>,
    );

    expect(screen.queryByText('Admin Secret View')).not.toBeInTheDocument();
    expect(screen.getByText('Auditor Portal Safe Landing')).toBeInTheDocument();
  });

  it('renders distinct verification outcomes in ProofVerificationPage', async () => {
    const sampleProof = {
      id: 'proof-1',
      snapshotId: 'snap-1',
      merkleTreeId: 'tree-1',
      attestationId: 'att-1',
      circuitVersion: 'SOLVENCY_MST_D4_V1',
      vkeyVersion: 'GROTH16_BN254_VK_V1',
      proofProtocol: 'GROTH16_BN254',
      publicInputSchemaVersion: 'SOLVENCY_PUBLIC_V1',
      merkleRoot: 'a'.repeat(64),
      attestationDigest: 'b'.repeat(64),
      totalLiabilitiesMinor: 650000,
      attestedAssetsMinor: 800000,
      solvent: true,
      status: 'VERIFIED_SOLVENT' as const,
      proofJson: '{"pi_a":[]}',
      publicInputsJson: '["1","2","3","650000","800000","4","5"]',
      proofHash: 'c'.repeat(64),
      generationTimeMs: 1200,
      generatedBy: 'admin-1',
      generatedAt: '2026-12-06T05:00:00Z',
    };

    vi.spyOn(apiClient, 'fetchPublishedProofs').mockResolvedValue([sampleProof]);
    vi.spyOn(apiClient, 'fetchCircuitVersions').mockResolvedValue([
      {
        id: 'cv-1',
        circuitVersion: 'SOLVENCY_MST_D4_V1',
        vkeyVersion: 'GROTH16_BN254_VK_V1',
        proofProtocol: 'GROTH16_BN254',
        publicInputSchemaVersion: 'SOLVENCY_PUBLIC_V1',
        treeDepth: 4,
        maxLeaves: 16,
        vkeySha256: 'd'.repeat(64),
        active: true,
        createdAt: '2026-12-06T05:00:00Z',
      },
    ]);
    vi.spyOn(apiClient, 'verifyStoredProof').mockResolvedValue({
      verificationId: 'ver-1',
      proofId: 'proof-1',
      snapshotId: 'snap-1',
      circuitVersion: 'SOLVENCY_MST_D4_V1',
      vkeyVersion: 'GROTH16_BN254_VK_V1',
      outcome: 'STALE_SNAPSHOT',
      cryptographicallyValid: true,
      solvent: false,
      details: 'Snapshot superseded by newer approved snapshot',
      verifiedBy: 'aud-1',
      verifiedAt: '2026-12-06T05:10:00Z',
    });

    render(
      <MemoryRouter>
        <ProofVerificationPage />
      </MemoryRouter>,
    );

    await waitFor(() => {
      expect(screen.getByText('Verify Stored Proof')).toBeInTheDocument();
    });

    fireEvent.click(screen.getByText('Verify Stored Proof'));

    await waitFor(() => {
      expect(screen.getAllByText('STALE_SNAPSHOT').length).toBeGreaterThanOrEqual(1);
    });
    expect(screen.getByText(/Stale snapshot:/i)).toBeInTheDocument();
  });
});
