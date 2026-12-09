import type {
  AdminLedgerAccountResponse,
  AnchorComparisonResponse,
  AnchorVerificationResponse,
  ApiResponse,
  AuditCheckpointResponse,
  AuditEvidenceResponse,
  AuditorAssignmentResponse,
  AuditReviewResponse,
  BankAttestationResponse,
  BankTrustedKeyResponse,
  CircuitVersionResponse,
  EvidenceType,
  ExternalAnchorResponse,
  LedgerEntryResponse,
  MerkleInclusionProofResponse,
  MerkleTreeResponse,
  MerkleTreeStructureResponse,
  PagedResponse,
  PopulationCompletenessReport,
  ProofJobStatusResponse,
  ProofRecordResponse,
  ProofVerificationResponse,
  ProofVerificationResult,
  ReconciliationReportResponse,
  ReviewDecision,
  SnapshotResponse,
  UserResponse,
  VerifySubmittedProofRequest,
} from '../types/api';
import { apiClient } from './api';

// Snapshots
export async function generateSnapshot(currency = 'INR', reason?: string): Promise<SnapshotResponse> {
  const response = await apiClient.post<ApiResponse<SnapshotResponse>>('/api/v1/snapshots/generate', {
    currency,
    reason,
  });
  return response.data.data;
}

export async function fetchSnapshots(currency?: string): Promise<SnapshotResponse[]> {
  const query = currency ? `?currency=${encodeURIComponent(currency)}` : '';
  const response = await apiClient.get<ApiResponse<SnapshotResponse[]>>(`/api/v1/snapshots${query}`);
  return response.data.data;
}

export async function fetchSnapshotById(snapshotId: string): Promise<SnapshotResponse> {
  const response = await apiClient.get<ApiResponse<SnapshotResponse>>(`/api/v1/snapshots/${snapshotId}`);
  return response.data.data;
}

export async function fetchSnapshotCompleteness(snapshotId: string): Promise<PopulationCompletenessReport> {
  const response = await apiClient.get<ApiResponse<PopulationCompletenessReport>>(
    `/api/v1/snapshots/${snapshotId}/completeness`,
  );
  return response.data.data;
}

// Auditor workflow
export async function fetchAvailableAuditors(): Promise<UserResponse[]> {
  const response = await apiClient.get<ApiResponse<UserResponse[]>>('/api/v1/auditor/auditors');
  return response.data.data;
}

export async function assignAuditor(snapshotId: string, auditorId: string): Promise<AuditorAssignmentResponse> {
  const response = await apiClient.post<ApiResponse<AuditorAssignmentResponse>>('/api/v1/auditor/assignments', {
    snapshotId,
    auditorId,
  });
  return response.data.data;
}

export async function fetchMyAssignments(): Promise<AuditorAssignmentResponse[]> {
  const response = await apiClient.get<ApiResponse<AuditorAssignmentResponse[]>>('/api/v1/auditor/assignments/me');
  return response.data.data;
}

export async function fetchSnapshotReconciliationForAuditor(
  snapshotId: string,
): Promise<ReconciliationReportResponse> {
  const response = await apiClient.get<ApiResponse<ReconciliationReportResponse>>(
    `/api/v1/auditor/snapshots/${snapshotId}/reconciliation`,
  );
  return response.data.data;
}

export async function fetchSnapshotEvidence(snapshotId: string): Promise<AuditEvidenceResponse[]> {
  const response = await apiClient.get<ApiResponse<AuditEvidenceResponse[]>>(
    `/api/v1/auditor/snapshots/${snapshotId}/evidence`,
  );
  return response.data.data;
}

export async function attachSnapshotEvidence(
  snapshotId: string,
  payload: { evidenceType: EvidenceType; reference: string; digest?: string },
): Promise<AuditEvidenceResponse> {
  const response = await apiClient.post<ApiResponse<AuditEvidenceResponse>>(
    `/api/v1/auditor/snapshots/${snapshotId}/evidence`,
    payload,
  );
  return response.data.data;
}

export async function submitAuditorReview(
  snapshotId: string,
  payload: { decision: ReviewDecision; findings: string },
): Promise<AuditReviewResponse> {
  const response = await apiClient.post<ApiResponse<AuditReviewResponse>>(
    `/api/v1/auditor/snapshots/${snapshotId}/review`,
    payload,
  );
  return response.data.data;
}

export async function promoteSnapshotEligibleForProof(snapshotId: string): Promise<SnapshotResponse> {
  const response = await apiClient.post<ApiResponse<SnapshotResponse>>(
    `/api/v1/auditor/snapshots/${snapshotId}/eligible-for-proof`,
  );
  return response.data.data;
}

// External anchoring
export async function anchorAuditCheckpoint(): Promise<AuditCheckpointResponse> {
  const response = await apiClient.post<ApiResponse<AuditCheckpointResponse>>('/api/v1/anchors/audit-checkpoints');
  return response.data.data;
}

export async function fetchAuditCheckpoints(): Promise<AuditCheckpointResponse[]> {
  const response = await apiClient.get<ApiResponse<AuditCheckpointResponse[]>>('/api/v1/anchors/audit-checkpoints');
  return response.data.data;
}

export async function anchorMerkleRoot(snapshotId: string, merkleRoot: string): Promise<ExternalAnchorResponse> {
  const response = await apiClient.post<ApiResponse<ExternalAnchorResponse>>('/api/v1/anchors/merkle-roots', {
    snapshotId,
    merkleRoot,
  });
  return response.data.data;
}

export async function fetchExternalAnchors(): Promise<ExternalAnchorResponse[]> {
  const response = await apiClient.get<ApiResponse<ExternalAnchorResponse[]>>('/api/v1/anchors/merkle-roots');
  return response.data.data;
}

export async function verifyMerkleAnchor(
  snapshotId: string,
  candidateMerkleRoot?: string,
): Promise<AnchorVerificationResponse> {
  const qs = candidateMerkleRoot ? `?candidateMerkleRoot=${encodeURIComponent(candidateMerkleRoot)}` : '';
  const response = await apiClient.get<ApiResponse<AnchorVerificationResponse>>(
    `/api/v1/anchors/merkle-roots/${snapshotId}/verify${qs}`,
  );
  return response.data.data;
}

// Bank attestations
export async function fetchTrustedBankKeys(): Promise<BankTrustedKeyResponse[]> {
  const response = await apiClient.get<ApiResponse<BankTrustedKeyResponse[]>>('/api/v1/attestations/keys');
  return response.data.data;
}

export async function fetchSnapshotAttestations(snapshotId: string): Promise<BankAttestationResponse[]> {
  const response = await apiClient.get<ApiResponse<BankAttestationResponse[]>>(
    `/api/v1/attestations/snapshot/${snapshotId}`,
  );
  return response.data.data;
}

export async function revokeBankAttestation(attestationId: string, reason: string): Promise<BankAttestationResponse> {
  const response = await apiClient.post<ApiResponse<BankAttestationResponse>>(
    `/api/v1/attestations/${attestationId}/revoke?reason=${encodeURIComponent(reason)}`,
  );
  return response.data.data;
}

// Merkle Sum Tree
export async function buildMerkleTree(snapshotId: string): Promise<MerkleTreeResponse> {
  const response = await apiClient.post<ApiResponse<MerkleTreeResponse>>(
    `/api/v1/merkle/snapshots/${snapshotId}/build`,
  );
  return response.data.data;
}

export async function fetchMerkleTree(snapshotId: string): Promise<MerkleTreeResponse> {
  const response = await apiClient.get<ApiResponse<MerkleTreeResponse>>(`/api/v1/merkle/snapshots/${snapshotId}`);
  return response.data.data;
}

export async function fetchCustomerInclusionProof(
  snapshotId: string,
  accountId: string,
): Promise<MerkleInclusionProofResponse> {
  const response = await apiClient.get<ApiResponse<MerkleInclusionProofResponse>>(
    `/api/v1/merkle/snapshots/${snapshotId}/accounts/${accountId}/proof`,
  );
  return response.data.data;
}

export async function verifyMerkleInclusionProof(
  proof: MerkleInclusionProofResponse,
): Promise<ProofVerificationResult> {
  const response = await apiClient.post<ApiResponse<ProofVerificationResult>>('/api/v1/merkle/verify-proof', proof);
  return response.data.data;
}

export async function compareMerkleWithAnchor(snapshotId: string): Promise<AnchorComparisonResponse> {
  const response = await apiClient.post<ApiResponse<AnchorComparisonResponse>>(
    `/api/v1/merkle/snapshots/${snapshotId}/compare-anchor`,
  );
  return response.data.data;
}

// ZK Proofs
export async function generateZkProof(snapshotId: string): Promise<ProofRecordResponse> {
  const response = await apiClient.post<ApiResponse<ProofRecordResponse>>(
    `/api/v1/proofs/snapshots/${snapshotId}/generate`,
  );
  return response.data.data;
}

export async function generateZkProofAsync(snapshotId: string): Promise<ProofJobStatusResponse> {
  const response = await apiClient.post<ApiResponse<ProofJobStatusResponse>>(
    `/api/v1/proofs/snapshots/${snapshotId}/generate-async`,
  );
  return response.data.data;
}

export async function fetchProofJobStatus(jobId: string): Promise<ProofJobStatusResponse> {
  const response = await apiClient.get<ApiResponse<ProofJobStatusResponse>>(
    `/api/v1/proofs/jobs/${jobId}/status`,
  );
  return response.data.data;
}

export async function fetchPublishedProofs(): Promise<ProofRecordResponse[]> {
  const response = await apiClient.get<ApiResponse<ProofRecordResponse[]>>('/api/v1/proofs/published');
  return response.data.data;
}

export async function fetchProofById(proofId: string): Promise<ProofRecordResponse> {
  const response = await apiClient.get<ApiResponse<ProofRecordResponse>>(`/api/v1/proofs/${proofId}`);
  return response.data.data;
}

export async function fetchProofsForSnapshot(snapshotId: string): Promise<ProofRecordResponse[]> {
  const response = await apiClient.get<ApiResponse<ProofRecordResponse[]>>(`/api/v1/proofs/snapshots/${snapshotId}`);
  return response.data.data;
}

export async function verifyStoredProof(proofId: string): Promise<ProofVerificationResponse> {
  const response = await apiClient.post<ApiResponse<ProofVerificationResponse>>(`/api/v1/proofs/${proofId}/verify`);
  return response.data.data;
}

export async function verifySubmittedProof(
  request: VerifySubmittedProofRequest,
): Promise<ProofVerificationResponse> {
  const response = await apiClient.post<ApiResponse<ProofVerificationResponse>>(
    '/api/v1/proofs/verify-independent',
    request,
  );
  return response.data.data;
}

export async function fetchCircuitVersions(): Promise<CircuitVersionResponse[]> {
  const response = await apiClient.get<ApiResponse<CircuitVersionResponse[]>>('/api/v1/proofs/circuits');
  return response.data.data;
}

export async function fetchProofVerifications(proofId: string): Promise<ProofVerificationResponse[]> {
  const response = await apiClient.get<ApiResponse<ProofVerificationResponse[]>>(
    `/api/v1/proofs/${proofId}/verifications`,
  );
  return response.data.data;
}

export async function fetchMerkleTreeStructure(snapshotId: string): Promise<MerkleTreeStructureResponse> {
  const response = await apiClient.get<ApiResponse<MerkleTreeStructureResponse>>(
    `/api/v1/merkle/snapshots/${snapshotId}/nodes`,
  );
  return response.data.data;
}

export async function fetchAdminLedgerAccounts(currency = 'INR'): Promise<AdminLedgerAccountResponse[]> {
  const response = await apiClient.get<ApiResponse<AdminLedgerAccountResponse[]>>(
    `/api/v1/admin/ledger/accounts?currency=${encodeURIComponent(currency)}`,
  );
  return response.data.data;
}

export async function fetchAdminLedgerEntries(params?: {
  ledgerAccountId?: string;
  side?: 'DEBIT' | 'CREDIT' | '';
  transactionId?: string;
  page?: number;
  size?: number;
}): Promise<PagedResponse<LedgerEntryResponse>> {
  const qs = new URLSearchParams();
  if (params?.ledgerAccountId) qs.set('ledgerAccountId', params.ledgerAccountId);
  if (params?.side) qs.set('side', params.side);
  if (params?.transactionId) qs.set('transactionId', params.transactionId);
  qs.set('page', String(params?.page ?? 0));
  qs.set('size', String(params?.size ?? 25));
  const response = await apiClient.get<ApiResponse<PagedResponse<LedgerEntryResponse>>>(
    `/api/v1/admin/ledger/entries?${qs.toString()}`,
  );
  return response.data.data;
}

export async function fetchTransactionEntries(transactionId: string): Promise<LedgerEntryResponse[]> {
  const response = await apiClient.get<ApiResponse<LedgerEntryResponse[]>>(
    `/api/v1/ledger/transactions/${transactionId}/entries`,
  );
  return response.data.data;
}

export async function fetchAuditEvents(): Promise<
  Array<{
    id: string;
    sequenceNumber: number;
    actorId: string | null;
    action: string;
    entityType: string;
    entityId: string | null;
    eventPayload: string;
    occurredAt: string;
    correlationId: string;
    previousHash: string;
    eventHash: string;
  }>
> {
  const response = await apiClient.get('/api/v1/audit/events');
  return response.data.data;
}

export async function fetchAuditEventsPaged(
  page = 0,
  size = 50,
): Promise<
  PagedResponse<{
    id: string;
    sequenceNumber: number;
    actorId: string | null;
    action: string;
    entityType: string;
    entityId: string | null;
    eventPayload: string;
    occurredAt: string;
    correlationId: string;
    previousHash: string;
    eventHash: string;
  }>
> {
  const response = await apiClient.get(`/api/v1/audit/events/paged?page=${page}&size=${size}`);
  return response.data.data;
}

export async function registerTrustedBankKey(payload: {
  institution: string;
  keyId: string;
  publicKeyBase64: string;
  validFrom: string;
  validUntil: string;
}): Promise<BankTrustedKeyResponse> {
  const response = await apiClient.post<ApiResponse<BankTrustedKeyResponse>>(
    '/api/v1/attestations/keys',
    payload,
  );
  return response.data.data;
}

export async function rotateTrustedBankKey(
  existingKeyId: string,
  payload: {
    newKeyId: string;
    publicKeyBase64: string;
    validFrom: string;
    validUntil: string;
    reason?: string;
  },
): Promise<BankTrustedKeyResponse> {
  const response = await apiClient.post<ApiResponse<BankTrustedKeyResponse>>(
    `/api/v1/attestations/keys/${encodeURIComponent(existingKeyId)}/rotate`,
    payload,
  );
  return response.data.data;
}

export async function revokeTrustedBankKey(keyId: string, reason: string): Promise<BankTrustedKeyResponse> {
  const response = await apiClient.post<ApiResponse<BankTrustedKeyResponse>>(
    `/api/v1/attestations/keys/${encodeURIComponent(keyId)}/revoke?reason=${encodeURIComponent(reason)}`,
  );
  return response.data.data;
}

export async function compromiseTrustedBankKey(keyId: string, reason: string): Promise<BankTrustedKeyResponse> {
  const response = await apiClient.post<ApiResponse<BankTrustedKeyResponse>>(
    `/api/v1/attestations/keys/${encodeURIComponent(keyId)}/compromise?reason=${encodeURIComponent(reason)}`,
  );
  return response.data.data;
}

export async function submitBankAttestation(payload: {
  institution: string;
  snapshotId: string;
  assetAmountMinor: number;
  currency: string;
  available: boolean;
  accountScope: string;
  issuedAt: string;
  expiresAt: string;
  keyId: string;
  signature: string;
}): Promise<BankAttestationResponse> {
  const response = await apiClient.post<ApiResponse<BankAttestationResponse>>(
    '/api/v1/attestations',
    payload,
  );
  return response.data.data;
}

export async function reverseTransactionAdmin(
  payload: {
    originalTransactionId: string;
    reason: string;
    correctedAmountMinor?: number;
  },
  idempotencyKey?: string,
): Promise<unknown> {
  const response = await apiClient.post('/api/v1/admin/ledger/reversals', payload, {
    headers: idempotencyKey ? { 'Idempotency-Key': idempotencyKey } : undefined,
  });
  return response.data.data;
}
