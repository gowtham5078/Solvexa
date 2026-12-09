export interface ApiResponse<T> {
  success: boolean;
  message: string;
  data: T;
  timestamp: string;
}

export interface ApiError {
  status: number;
  error: string;
  message: string;
  path: string;
  timestamp: string;
  validationErrors?: Record<string, string>;
}

export interface HealthStatus {
  service: string;
  status: string;
  milestone: string;
  redis?: string;
}

export type Role = 'CUSTOMER' | 'ADMIN' | 'AUDITOR';

export interface UserResponse {
  id: string;
  name: string;
  email: string;
  role: Role;
  enabled?: boolean;
  locked?: boolean;
  mustChangePassword?: boolean;
  createdAt: string;
}

export interface PagedResponse<T> {
  content: T[];
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
  first: boolean;
  last: boolean;
}

export interface ProvisionStaffRequest {
  name: string;
  email: string;
  role: 'ADMIN' | 'AUDITOR';
  temporaryPassword?: string;
  generateInvitationToken: boolean;
}

export interface ProvisionStaffResponse {
  user: UserResponse;
  invitationToken: string | null;
  invitationExpiresAt: string | null;
}

export interface AdminUserDetailResponse {
  user: UserResponse;
  accounts: AccountResponse[];
}

export interface AuthResponse {
  accessToken: string;
  tokenType: string;
  expiresInMs: number;
  user: UserResponse;
}

export type AccountStatus = 'ACTIVE' | 'FROZEN' | 'CLOSED';

export interface AccountResponse {
  id: string;
  userId: string;
  ownerName: string;
  ownerEmail: string;
  accountNumber: string;
  currency: string;
  status: AccountStatus;
  ledgerAccountId: string | null;
  createdAt: string;
}

export type TransactionType = 'DEPOSIT' | 'WITHDRAWAL' | 'TRANSFER' | 'REVERSAL';
export type TransactionStatus = 'PENDING' | 'COMPLETED' | 'FAILED';

export interface TransactionResponse {
  id: string;
  transactionType: TransactionType;
  status: TransactionStatus;
  amountMinor: number;
  currency: string;
  idempotencyKey: string;
  initiatedByUserId: string;
  sourceAccountId: string | null;
  sourceAccountNumber: string | null;
  destinationAccountId: string | null;
  destinationAccountNumber: string | null;
  idempotentReplay: boolean;
  createdAt: string;
  referenceInfo?: string | null;
  reversedTransactionId?: string | null;
  correctedFromTransactionId?: string | null;
  postedAt?: string | null;
}

export interface AccountBalanceResponse {
  accountId: string;
  accountNumber: string;
  ledgerAccountId: string;
  currency: string;
  totalCreditsMinor: number;
  totalDebitsMinor: number;
  balanceMinor: number;
  calculatedAt: string;
}

export interface ReconciliationReportResponse {
  currency: string;
  globalTotalDebitsMinor: number;
  globalTotalCreditsMinor: number;
  debitsEqualCredits: boolean;
  totalBankCashAssetsMinor: number;
  totalCustomerLiabilitiesMinor: number;
  sumOfIndividualCustomerBalancesMinor: number;
  liabilitiesConsistent: boolean;
  solvent: boolean;
  customerAccountCount: number;
  customerBalances: AccountBalanceResponse[];
  reconciledAt: string;
}

export interface AuditChainVerificationResponse {
  valid: boolean;
  checkedEvents: number;
  latestSequence: number;
  latestHash: string;
  brokenAtSequence: number | null;
  failureReason: string | null;
  verifiedAt: string;
}

export type SnapshotStatus = 'CREATED' | 'COMPLETED' | 'FAILED';
export type SnapshotReviewStatus =
  | 'CREATED'
  | 'RECONCILED'
  | 'UNDER_EXTERNAL_REVIEW'
  | 'APPROVED'
  | 'REJECTED'
  | 'ELIGIBLE_FOR_PROOF';

export interface PopulationCompletenessReport {
  currency: string;
  ledgerWatermark: number;
  registryTotalAccounts: number;
  activeAccountsCount: number;
  frozenAccountsCount: number;
  closedAccountsCount: number;
  closedNonZeroAccountsCount: number;
  includedAccountsCount: number;
  customerLiabilityLedgersCount: number;
  missingLedgerMappingAccountIds: string[];
  orphanLedgerAccountIds: string[];
  duplicateAccountIds: string[];
  excludedClosedAccountIds: string[];
  debitsEqualCreditsAtWatermark: boolean;
  liabilitiesMatchLedgerAtWatermark: boolean;
  zeroNonCompletedEntriesAtWatermark: boolean;
  populationComplete: boolean;
  discrepancies: string[];
}

export interface SnapshotBalanceResponse {
  accountId: string;
  accountNumber: string;
  balanceMinor: number;
  currency: string;
}

export interface SnapshotResponse {
  id: string;
  currency: string;
  cutoffTime: string;
  ledgerWatermark: number;
  accountCount: number;
  totalLiabilitiesMinor: number;
  totalBankAssetsMinor: number;
  status: SnapshotStatus;
  reviewStatus: SnapshotReviewStatus;
  approvedReviewId: string | null;
  reconciliationPassed: boolean;
  supersedesSnapshotId: string | null;
  creationReason: string;
  populationEvidence: PopulationCompletenessReport | null;
  balances?: SnapshotBalanceResponse[] | null;
  createdBy: string;
  createdAt: string;
}

export type AssignmentStatus = 'ASSIGNED' | 'COMPLETED' | 'REVOKED';
export type EvidenceType =
  | 'ACCOUNT_REGISTRY_COUNT'
  | 'LEDGER_TRIAL_BALANCE'
  | 'WATERMARK_CUTOFF_PROOF'
  | 'BANK_STATEMENTS'
  | 'RECONCILIATION_REPORT'
  | 'EXTERNAL_ATTESTATION_REF';
export type ReviewDecision = 'APPROVED' | 'REJECTED';

export interface AuditorAssignmentResponse {
  id: string;
  auditorId: string;
  snapshotId: string;
  assignmentStatus: AssignmentStatus;
  snapshotReviewStatus: SnapshotReviewStatus;
  assignedBy: string;
  assignedAt: string;
}

export interface AuditEvidenceResponse {
  id: string;
  snapshotId: string;
  evidenceType: EvidenceType;
  reference: string;
  digest: string;
  attachedBy: string;
  attachedAt: string;
}

export interface AuditReviewResponse {
  id: string;
  snapshotId: string;
  auditorId: string;
  decision: ReviewDecision;
  findings: string;
  reviewedAt: string;
}

export type AnchorStatus = 'ANCHORED' | 'VERIFIED' | 'MISMATCH';

export interface AuditCheckpointResponse {
  id: string;
  checkpointCode: string;
  latestSequence: number;
  latestEventId: string;
  auditChainHash: string;
  externalStoreRef: string;
  receiptDigest: string;
  status: AnchorStatus;
  anchoredAt: string;
}

export interface ExternalAnchorResponse {
  id: string;
  snapshotId: string;
  anchorType: string;
  merkleRoot: string;
  totalLiabilitiesMinor: number;
  accountCount: number;
  ledgerWatermark: number;
  hashAlgorithm: string;
  approvalReference: string | null;
  externalReceiptRef: string;
  receiptDigest: string;
  status: AnchorStatus;
  anchoredAt: string;
}

export interface AnchorVerificationResponse {
  valid: boolean;
  anchorId: string | null;
  message: string;
  verifiedAt: string;
}

export type AttestationStatus = 'ACCEPTED' | 'REJECTED' | 'SUPERSEDED' | 'REVOKED';

export interface BankTrustedKeyResponse {
  id: string;
  institution: string;
  keyId: string;
  publicKeyBase64: string;
  algorithm?: string;
  status?: 'PENDING' | 'ACTIVE' | 'EXPIRED' | 'REVOKED' | 'COMPROMISED' | 'SUPERSEDED';
  validFrom: string;
  validUntil: string;
  revoked: boolean;
  revokedAt?: string | null;
  revocationReason?: string | null;
  replacementKeyId?: string | null;
  lastUsedAt?: string | null;
  createdAt: string;
}

export interface BankAttestationResponse {
  id: string;
  institution: string;
  snapshotId: string;
  assetAmountMinor: number;
  currency: string;
  available: boolean;
  accountScope: string;
  issuedAt: string;
  expiresAt: string;
  keyId: string;
  attestationDigest: string;
  status: AttestationStatus;
  rejectionReason: string | null;
  verifiedAt: string;
}

export interface MerkleTreeResponse {
  id: string;
  snapshotId: string;
  rootHash: string;
  rootSumMinor: number;
  leafCount: number;
  customerCount: number;
  treeDepth: number;
  hashAlgorithm: string;
  anchorMatch: boolean | null;
  createdBy: string;
  createdAt: string;
}

export interface MerkleProofStep {
  level: number;
  siblingIndex: number;
  siblingOnLeft: boolean;
  siblingHash: string;
  siblingSumMinor: number;
}

export interface MerkleInclusionProofResponse {
  snapshotId: string;
  treeId: string;
  accountId: string;
  leafIndex: number;
  balanceMinor: number;
  saltHex: string;
  leafHash: string;
  rootHash: string;
  rootSumMinor: number;
  treeDepth: number;
  hashAlgorithm: string;
  siblings: MerkleProofStep[];
}

export interface ProofVerificationResult {
  valid: boolean;
  computedRootHash: string;
  computedRootSumMinor: number;
  message: string;
}

export interface AnchorComparisonResponse {
  valid: boolean;
  snapshotId: string;
  treeId: string;
  recomputedRootHash: string;
  recomputedRootSumMinor: number;
  snapshotLiabilitiesMinor: number;
  message: string;
}

export type ProofStatus =
  | 'GENERATED'
  | 'VERIFIED_SOLVENT'
  | 'VERIFIED_NOT_SOLVENT'
  | 'INVALID_PROOF'
  | 'FAILED';

export type VerificationOutcome =
  | 'VERIFIED_SOLVENT'
  | 'VERIFIED_NOT_SOLVENT'
  | 'INVALID_PROOF'
  | 'MISSING_ATTESTATION'
  | 'STALE_SNAPSHOT';

export interface CircuitVersionResponse {
  id: string;
  circuitVersion: string;
  vkeyVersion: string;
  proofProtocol: string;
  publicInputSchemaVersion: string;
  treeDepth: number;
  maxLeaves: number;
  vkeySha256: string;
  active: boolean;
  createdAt: string;
}

export interface ProofRecordResponse {
  id: string;
  snapshotId: string;
  merkleTreeId: string;
  attestationId: string;
  circuitVersion: string;
  vkeyVersion: string;
  proofProtocol: string;
  publicInputSchemaVersion: string;
  merkleRoot: string;
  attestationDigest: string;
  totalLiabilitiesMinor: number;
  attestedAssetsMinor: number;
  solvent: boolean;
  status: ProofStatus;
  proofJson: string;
  publicInputsJson: string;
  proofHash: string;
  generationTimeMs: number;
  generatedBy: string;
  generatedAt: string;
}

export interface ProofVerificationResponse {
  verificationId: string;
  proofId: string | null;
  snapshotId: string | null;
  circuitVersion: string;
  vkeyVersion: string;
  outcome: VerificationOutcome;
  cryptographicallyValid: boolean;
  solvent: boolean;
  details: string;
  verifiedBy: string;
  verifiedAt: string;
}

export interface VerifySubmittedProofRequest {
  snapshotId: string;
  circuitVersion: string;
  vkeyVersion: string;
  proofJson: string;
  publicSignals: string[];
}

export type ProofJobStatus = 'QUEUED' | 'PROCESSING' | 'COMPLETED' | 'FAILED';

export interface ProofJobStatusResponse {
  jobId: string;
  snapshotId: string;
  requestedBy: string;
  status: ProofJobStatus;
  progress: number;
  message: string;
  proofId: string | null;
  createdAt: string;
  updatedAt: string;
}

export interface AccountStatementResponse {
  accountId: string;
  accountNumber: string;
  currency: string;
  from: string | null;
  to: string | null;
  openingBalanceMinor: number;
  closingBalanceMinor: number;
  totalCreditsMinor: number;
  totalDebitsMinor: number;
  entryCount: number;
  entries: LedgerEntryResponse[];
}

export interface CustomerTransactionSummaryResponse {
  totalBalanceMinor: number;
  activeAccountCount: number;
  totalAccountCount: number;
  totalTransactionCount: number;
  monthlyDepositsMinor: number;
  monthlyWithdrawalsMinor: number;
  monthlyBuckets: Array<{
    month: string;
    depositsMinor: number;
    withdrawalsMinor: number;
    transfersInMinor: number;
    transfersOutMinor: number;
  }>;
}

export interface LedgerEntryResponse {
  id: string;
  transactionId: string;
  ledgerAccountId: string;
  ledgerAccountName: string;
  ledgerAccountType: 'BANK_CASH_ASSET' | 'CUSTOMER_DEPOSIT_LIABILITY';
  ownerAccountId: string | null;
  ownerAccountNumber: string | null;
  entrySide: 'DEBIT' | 'CREDIT';
  amountMinor: number;
  currency: string;
  createdAt: string;
  postedAt: string;
}

export interface AdminLedgerAccountResponse {
  id: string;
  accountName: string;
  accountType: 'BANK_CASH_ASSET' | 'CUSTOMER_DEPOSIT_LIABILITY';
  ownerAccountId: string | null;
  ownerAccountNumber: string | null;
  ownerName: string;
  currency: string;
  status: 'ACTIVE' | 'INACTIVE';
  totalDebitsMinor: number;
  totalCreditsMinor: number;
  balanceMinor: number;
  createdAt: string;
}

export interface AdminAnalyticsResponse {
  currency: string;
  totalLiabilitiesMinor: number;
  totalInternalBankAssetsMinor: number;
  latestAttestedAssetsMinor: number | null;
  solvencyCoveragePercent: number | null;
  totalCustomers: number;
  totalAccounts: number;
  activeAccounts: number;
  frozenAccounts: number;
  closedAccounts: number;
  pendingAuditReviews: number;
  totalSnapshots: number;
  totalTransactions: number;
  failedTransactions: number;
  latestSnapshot: SnapshotResponse | null;
  latestProof: ProofRecordResponse | null;
  dailyFlows: Array<{
    date: string;
    depositsMinor: number;
    withdrawalsMinor: number;
    transfersMinor: number;
    transactionCount: number;
  }>;
  snapshotHistory: Array<{
    snapshotId: string;
    createdAt: string;
    liabilitiesMinor: number;
    assetsMinor: number;
    coveragePercent: number;
    reviewStatus: string;
  }>;
}

export interface SystemHealthResponse {
  applicationStatus: string;
  databaseStatus: string;
  redisStatus: string;
  kafkaEnabled: boolean;
  outboxPendingCount: number;
  outboxPublishedCount: number;
  outboxFailedCount: number;
  consumerFailureCount: number;
  auditChainValid: boolean;
  auditCheckedEvents: number;
  failedTransactionsCount: number;
  zkProofGenerationCount: number;
  zkProofGenerationMeanMs: number;
  apiRequestCount: number;
  checkedAt: string;
}

export interface MerkleNodeView {
  id: string;
  level: number;
  index: number;
  nodeHash: string;
  nodeSumMinor: number | null;
  leftChildId: string | null;
  rightChildId: string | null;
  sumRedacted: boolean;
  emptyLeaf: boolean | null;
}

export interface MerkleTreeStructureResponse {
  tree: MerkleTreeResponse;
  leafSumsRedacted: boolean;
  nodes: MerkleNodeView[];
}
