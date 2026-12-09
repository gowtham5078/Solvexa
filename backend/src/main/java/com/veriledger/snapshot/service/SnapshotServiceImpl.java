package com.veriledger.snapshot.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.veriledger.account.entity.Account;
import com.veriledger.account.entity.AccountStatus;
import com.veriledger.account.repository.AccountRepository;
import com.veriledger.audit.service.AuditService;
import com.veriledger.auditor.entity.AuditEvidence;
import com.veriledger.auditor.entity.EvidenceType;
import com.veriledger.auditor.repository.AuditEvidenceRepository;
import com.veriledger.auditor.repository.AuditorAssignmentRepository;
import com.veriledger.identity.entity.Role;
import com.veriledger.common.exception.BusinessException;
import com.veriledger.common.exception.ResourceNotFoundException;
import com.veriledger.common.metrics.VeriLedgerMetrics;
import com.veriledger.events.model.KafkaTopics;
import com.veriledger.events.outbox.OutboxService;
import com.veriledger.ledger.entity.EntrySide;
import com.veriledger.ledger.entity.LedgerAccount;
import com.veriledger.ledger.entity.LedgerAccountType;
import com.veriledger.ledger.repository.LedgerAccountRepository;
import com.veriledger.ledger.repository.LedgerEntryRepository;
import com.veriledger.redis.DashboardCacheInvalidator;
import com.veriledger.redis.RedisConfig;
import com.veriledger.snapshot.dto.GenerateSnapshotRequest;
import com.veriledger.snapshot.dto.PopulationCompletenessReport;
import com.veriledger.snapshot.dto.SnapshotBalanceResponse;
import com.veriledger.snapshot.dto.SnapshotResponse;
import com.veriledger.snapshot.entity.FinancialSnapshot;
import com.veriledger.snapshot.entity.SnapshotBalance;
import com.veriledger.snapshot.entity.SnapshotStatus;
import com.veriledger.snapshot.repository.FinancialSnapshotRepository;
import com.veriledger.snapshot.repository.SnapshotBalanceRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
public class SnapshotServiceImpl implements SnapshotService {

    private static final Logger log = LoggerFactory.getLogger(SnapshotServiceImpl.class);
    private static final Set<String> SUPPORTED_CURRENCIES = Set.of("INR");
    private static final HexFormat HEX = HexFormat.of();

    private final FinancialSnapshotRepository snapshotRepository;
    private final SnapshotBalanceRepository snapshotBalanceRepository;
    private final AccountRepository accountRepository;
    private final LedgerAccountRepository ledgerAccountRepository;
    private final LedgerEntryRepository ledgerEntryRepository;
    private final AuditEvidenceRepository auditEvidenceRepository;
    private final AuditorAssignmentRepository auditorAssignmentRepository;
    private final AuditService auditService;
    private final OutboxService outboxService;
    private final ObjectMapper objectMapper;
    private final VeriLedgerMetrics metrics;
    private final DashboardCacheInvalidator cacheInvalidator;

    public SnapshotServiceImpl(
            FinancialSnapshotRepository snapshotRepository,
            SnapshotBalanceRepository snapshotBalanceRepository,
            AccountRepository accountRepository,
            LedgerAccountRepository ledgerAccountRepository,
            LedgerEntryRepository ledgerEntryRepository,
            AuditEvidenceRepository auditEvidenceRepository,
            AuditorAssignmentRepository auditorAssignmentRepository,
            AuditService auditService,
            OutboxService outboxService,
            ObjectMapper objectMapper,
            VeriLedgerMetrics metrics,
            DashboardCacheInvalidator cacheInvalidator) {
        this.snapshotRepository = snapshotRepository;
        this.snapshotBalanceRepository = snapshotBalanceRepository;
        this.accountRepository = accountRepository;
        this.ledgerAccountRepository = ledgerAccountRepository;
        this.ledgerEntryRepository = ledgerEntryRepository;
        this.auditEvidenceRepository = auditEvidenceRepository;
        this.auditorAssignmentRepository = auditorAssignmentRepository;
        this.auditService = auditService;
        this.outboxService = outboxService;
        this.objectMapper = objectMapper;
        this.metrics = metrics;
        this.cacheInvalidator = cacheInvalidator;
    }

    @Override
    @Transactional
    public SnapshotResponse generateSnapshot(UUID actorUserId, GenerateSnapshotRequest request) {
        Instant startedAt = Instant.now();
        String currency = resolveCurrency(request != null ? request.currency() : null);
        UUID supersedesId = request != null ? request.supersedesSnapshotId() : null;
        String reason = resolveReason(request != null ? request.reason() : null, supersedesId);

        // Lock bank cash ledger row in single query BEFORE reading watermark or balances so all
        // deposit, withdrawal, and transfer transactions for this currency are serialized across capture.
        ledgerAccountRepository.findByAccountTypeAndCurrencyAndOwnerAccountIsNullForUpdate(
                LedgerAccountType.BANK_CASH_ASSET, currency);

        if (supersedesId != null) {
            FinancialSnapshot previous = snapshotRepository.findById(supersedesId)
                    .orElseThrow(() -> new ResourceNotFoundException("Superseded snapshot not found"));
            if (!previous.getCurrency().equals(currency)) {
                throw new BusinessException(
                        "Superseding snapshot currency (" + currency + ") must match previous snapshot currency ("
                                + previous.getCurrency() + ")",
                        HttpStatus.BAD_REQUEST
                );
            }
        }

        Instant cutoffTime = Instant.now();
        long watermark = ledgerEntryRepository.findMaxCompletedLedgerSequence();
        UUID snapshotId = UUID.randomUUID();

        List<Account> registryAccounts = accountRepository.findAllByCurrencyOrderByCreatedAtAsc(currency);
        List<LedgerAccount> customerLedgers = ledgerAccountRepository
                .findAllByAccountTypeAndCurrencyOrderByCreatedAtAsc(
                        LedgerAccountType.CUSTOMER_DEPOSIT_LIABILITY, currency);

        Map<UUID, LedgerAccount> ledgerByOwnerAccountId = new LinkedHashMap<>();
        List<UUID> orphanLedgerAccountIds = new ArrayList<>();
        for (LedgerAccount la : customerLedgers) {
            if (la.getOwnerAccount() == null) {
                orphanLedgerAccountIds.add(la.getId());
            } else {
                ledgerByOwnerAccountId.put(la.getOwnerAccount().getId(), la);
            }
        }

        int activeCount = 0;
        int frozenCount = 0;
        int closedCount = 0;
        int closedNonZeroCount = 0;
        List<UUID> missingLedgerMappingIds = new ArrayList<>();
        List<UUID> duplicateAccountIds = new ArrayList<>();
        List<UUID> excludedClosedAccountIds = new ArrayList<>();
        List<String> discrepancies = new ArrayList<>();
        Set<UUID> seenAccountIds = new HashSet<>();

        List<EligibleAccountBalance> eligibleBalances = new ArrayList<>();
        long computedLiabilitiesSum = 0L;

        for (Account account : registryAccounts) {
            if (!seenAccountIds.add(account.getId())) {
                duplicateAccountIds.add(account.getId());
                discrepancies.add("Duplicate account in registry: " + account.getId());
                continue;
            }

            if (account.getStatus() == AccountStatus.ACTIVE) {
                activeCount++;
            } else if (account.getStatus() == AccountStatus.FROZEN) {
                frozenCount++;
            } else if (account.getStatus() == AccountStatus.CLOSED) {
                closedCount++;
            }

            LedgerAccount ledgerAccount = ledgerByOwnerAccountId.get(account.getId());
            if (ledgerAccount == null) {
                missingLedgerMappingIds.add(account.getId());
                discrepancies.add("Missing customer liability ledger account for " + account.getAccountNumber());
                continue;
            }

            long credits = ledgerEntryRepository.sumByLedgerAccountIdAndEntrySideUpToWatermark(
                    ledgerAccount.getId(), EntrySide.CREDIT, watermark);
            long debits = ledgerEntryRepository.sumByLedgerAccountIdAndEntrySideUpToWatermark(
                    ledgerAccount.getId(), EntrySide.DEBIT, watermark);
            long balance = credits - debits;

            if (balance < 0) {
                discrepancies.add("Negative ledger balance (" + balance + " paise) for account "
                        + account.getAccountNumber());
            }

            if (account.getStatus() == AccountStatus.CLOSED) {
                if (balance == 0L) {
                    excludedClosedAccountIds.add(account.getId());
                    continue;
                }
                closedNonZeroCount++;
                discrepancies.add("Closed account " + account.getAccountNumber()
                        + " has non-zero balance: " + balance + " paise");
            }

            computedLiabilitiesSum = Math.addExact(computedLiabilitiesSum, balance);
            eligibleBalances.add(new EligibleAccountBalance(account, ledgerAccount, credits, debits, balance));
        }

        if (!orphanLedgerAccountIds.isEmpty()) {
            discrepancies.add("Found " + orphanLedgerAccountIds.size() + " orphan customer liability ledger accounts");
        }

        long globalDebits = ledgerEntryRepository.sumAllByCurrencyAndEntrySideUpToWatermark(
                currency, EntrySide.DEBIT, watermark);
        long globalCredits = ledgerEntryRepository.sumAllByCurrencyAndEntrySideUpToWatermark(
                currency, EntrySide.CREDIT, watermark);
        boolean debitsEqualCredits = globalDebits == globalCredits;
        if (!debitsEqualCredits) {
            discrepancies.add("Global debits (" + globalDebits + ") != credits (" + globalCredits + ") at watermark " + watermark);
        }

        long ledgerAggregateLiabilities = ledgerEntryRepository.sumLiabilityBalanceByTypeAndCurrencyUpToWatermark(
                LedgerAccountType.CUSTOMER_DEPOSIT_LIABILITY, currency, watermark);
        boolean liabilitiesMatchLedger = computedLiabilitiesSum == ledgerAggregateLiabilities;
        if (!liabilitiesMatchLedger) {
            discrepancies.add("Sum of eligible customer balances (" + computedLiabilitiesSum
                    + ") != aggregate ledger liabilities (" + ledgerAggregateLiabilities + ")");
        }

        long nonCompletedCount = ledgerEntryRepository.countNonCompletedEntriesUpToWatermark(currency, watermark);
        boolean zeroNonCompleted = nonCompletedCount == 0L;
        if (!zeroNonCompleted) {
            discrepancies.add("Found " + nonCompletedCount + " non-COMPLETED ledger entries within watermark " + watermark);
        }

        long bankCashAssets = ledgerEntryRepository.sumAssetBalanceByTypeAndCurrencyUpToWatermark(
                LedgerAccountType.BANK_CASH_ASSET, currency, watermark);

        boolean populationComplete = discrepancies.isEmpty()
                && missingLedgerMappingIds.isEmpty()
                && orphanLedgerAccountIds.isEmpty()
                && duplicateAccountIds.isEmpty()
                && closedNonZeroCount == 0
                && debitsEqualCredits
                && liabilitiesMatchLedger
                && zeroNonCompleted;

        PopulationCompletenessReport completeness = new PopulationCompletenessReport(
                currency,
                watermark,
                registryAccounts.size(),
                activeCount,
                frozenCount,
                closedCount,
                closedNonZeroCount,
                eligibleBalances.size(),
                customerLedgers.size(),
                missingLedgerMappingIds,
                orphanLedgerAccountIds,
                duplicateAccountIds,
                excludedClosedAccountIds,
                debitsEqualCredits,
                liabilitiesMatchLedger,
                zeroNonCompleted,
                populationComplete,
                discrepancies
        );

        SnapshotStatus finalStatus = populationComplete ? SnapshotStatus.COMPLETED : SnapshotStatus.FAILED;
        String serializedEvidence = serializeEvidence(completeness);

        FinancialSnapshot snapshot = snapshotRepository.save(new FinancialSnapshot(
                snapshotId,
                currency,
                cutoffTime,
                watermark,
                eligibleBalances.size(),
                computedLiabilitiesSum,
                bankCashAssets,
                finalStatus,
                populationComplete,
                supersedesId,
                reason,
                serializedEvidence,
                actorUserId
        ));

        List<SnapshotBalance> savedBalances = List.of();
        if (populationComplete && !eligibleBalances.isEmpty()) {
            List<SnapshotBalance> balanceEntities = eligibleBalances.stream()
                    .map(eb -> new SnapshotBalance(
                            UUID.randomUUID(),
                            snapshot,
                            eb.account(),
                            eb.ledgerAccount(),
                            eb.account().getAccountNumber(),
                            currency,
                            eb.credits(),
                            eb.debits(),
                            eb.balance()
                    ))
                    .toList();
            savedBalances = snapshotBalanceRepository.saveAll(balanceEntities);
        }

        if (populationComplete) {
            attachBaselineEvidence(snapshot.getId(), currency, watermark, completeness, computedLiabilitiesSum, actorUserId);
        }

        String auditAction = populationComplete ? "SNAPSHOT_GENERATED" : "SNAPSHOT_FAILED";
        Map<String, Object> eventMeta = new LinkedHashMap<>();
        eventMeta.put("snapshotId", snapshot.getId().toString());
        eventMeta.put("currency", currency);
        eventMeta.put("ledgerWatermark", watermark);
        eventMeta.put("accountCount", eligibleBalances.size());
        eventMeta.put("totalLiabilitiesMinor", computedLiabilitiesSum);
        eventMeta.put("totalBankAssetsMinor", bankCashAssets);
        eventMeta.put("status", finalStatus.name());
        if (supersedesId != null) {
            eventMeta.put("supersedesSnapshotId", supersedesId.toString());
        }

        auditService.recordEvent(
                actorUserId,
                auditAction,
                "SNAPSHOT",
                snapshot.getId(),
                snapshot.getId().toString(),
                eventMeta
        );

        outboxService.enqueue(
                "SNAPSHOT",
                snapshot.getId(),
                auditAction,
                KafkaTopics.SNAPSHOT_EVENTS,
                snapshot.getId().toString(),
                null,
                computedLiabilitiesSum,
                currency,
                eventMeta
        );
        outboxService.enqueue(
                "RECONCILIATION",
                snapshot.getId(),
                populationComplete ? "RECONCILIATION_PASSED" : "RECONCILIATION_FAILED",
                KafkaTopics.RECONCILIATION_EVENTS,
                snapshot.getId().toString(),
                null,
                computedLiabilitiesSum,
                currency,
                eventMeta
        );

        log.info("Snapshot {} finished status={} currency={} watermark={} accounts={} liabilities={}",
                snapshot.getId(), finalStatus, currency, watermark, eligibleBalances.size(), computedLiabilitiesSum);
        metrics.recordSnapshotDuration(Duration.between(startedAt, Instant.now()), populationComplete);
        cacheInvalidator.evictAdminDashboardAfterCommit();

        return SnapshotResponse.from(
                snapshot,
                completeness,
                savedBalances.stream().map(SnapshotBalanceResponse::from).toList()
        );
    }

    @Override
    @Transactional(readOnly = true)
    public SnapshotResponse getSnapshotById(UUID snapshotId) {
        FinancialSnapshot snapshot = snapshotRepository.findById(snapshotId)
                .orElseThrow(() -> new ResourceNotFoundException("Snapshot not found"));
        PopulationCompletenessReport evidence = deserializeEvidence(snapshot.getPopulationEvidence());
        List<SnapshotBalanceResponse> balances = snapshotBalanceRepository
                .findAllBySnapshotIdOrderByAccountNumberAsc(snapshotId)
                .stream()
                .map(SnapshotBalanceResponse::from)
                .toList();
        return SnapshotResponse.from(snapshot, evidence, balances);
    }

    @Override
    @Transactional(readOnly = true)
    @Cacheable(
            cacheNames = RedisConfig.CACHE_ADMIN_DASHBOARD,
            key = "'dashboard:admin:snapshots:' + (#currency == null || #currency.isBlank() ? 'ALL' : #currency.trim().toUpperCase())"
    )
    public List<SnapshotResponse> listSnapshots(String currency) {
        List<FinancialSnapshot> snapshots = (currency == null || currency.isBlank())
                ? snapshotRepository.findAllByOrderByCreatedAtDesc()
                : snapshotRepository.findAllByCurrencyOrderByCreatedAtDesc(resolveCurrency(currency));

        return snapshots.stream()
                .map(s -> SnapshotResponse.from(
                        s,
                        deserializeEvidence(s.getPopulationEvidence()),
                        new ArrayList<>()
                ))
                .collect(Collectors.toCollection(ArrayList::new));
    }

    @Override
    @Transactional(readOnly = true)
    public SnapshotResponse getSnapshotByIdForPrincipal(UUID snapshotId, UUID requesterId, Role requesterRole) {
        if (requesterRole == Role.AUDITOR) {
            if (!auditorAssignmentRepository.existsByAuditorIdAndSnapshotId(requesterId, snapshotId)) {
                throw new BusinessException("You are not assigned to this audit snapshot", HttpStatus.FORBIDDEN);
            }
            FinancialSnapshot snapshot = snapshotRepository.findById(snapshotId)
                    .orElseThrow(() -> new ResourceNotFoundException("Snapshot not found"));
            PopulationCompletenessReport evidence = deserializeEvidence(snapshot.getPopulationEvidence());
            return SnapshotResponse.from(snapshot, evidence, List.of());
        }
        return getSnapshotById(snapshotId);
    }

    @Override
    @Transactional(readOnly = true)
    public List<SnapshotResponse> listSnapshotsForPrincipal(String currency, UUID requesterId, Role requesterRole) {
        if (requesterRole == Role.AUDITOR) {
            Set<UUID> assignedIds = auditorAssignmentRepository.findAllByAuditorIdOrderByAssignedAtDesc(requesterId)
                    .stream()
                    .map(a -> a.getSnapshotId())
                    .collect(Collectors.toSet());
            if (assignedIds.isEmpty()) {
                return List.of();
            }
            List<FinancialSnapshot> snapshots = (currency == null || currency.isBlank())
                    ? snapshotRepository.findAllByOrderByCreatedAtDesc()
                    : snapshotRepository.findAllByCurrencyOrderByCreatedAtDesc(resolveCurrency(currency));
            return snapshots.stream()
                    .filter(s -> assignedIds.contains(s.getId()))
                    .map(s -> SnapshotResponse.from(s, deserializeEvidence(s.getPopulationEvidence()), List.of()))
                    .toList();
        }
        return listSnapshots(currency);
    }

    @Override
    @Transactional(readOnly = true)
    public PopulationCompletenessReport getPopulationCompletenessForPrincipal(
            UUID snapshotId, UUID requesterId, Role requesterRole) {
        if (requesterRole == Role.AUDITOR
                && !auditorAssignmentRepository.existsByAuditorIdAndSnapshotId(requesterId, snapshotId)) {
            throw new BusinessException("You are not assigned to this audit snapshot", HttpStatus.FORBIDDEN);
        }
        return getPopulationCompleteness(snapshotId);
    }

    @Override
    @Transactional(readOnly = true)
    public PopulationCompletenessReport getPopulationCompleteness(UUID snapshotId) {
        FinancialSnapshot snapshot = snapshotRepository.findById(snapshotId)
                .orElseThrow(() -> new ResourceNotFoundException("Snapshot not found"));
        return deserializeEvidence(snapshot.getPopulationEvidence());
    }

    @Override
    public void rejectSnapshotUpdate(UUID snapshotId) {
        throw new BusinessException(
                "Snapshot " + snapshotId + " is immutable once finalized; generate a new superseding snapshot instead",
                HttpStatus.CONFLICT
        );
    }

    @Override
    public void rejectSnapshotDeletion(UUID snapshotId) {
        throw new BusinessException(
                "Snapshot " + snapshotId + " is immutable and cannot be deleted",
                HttpStatus.CONFLICT
        );
    }

    private String resolveCurrency(String currency) {
        String normalized = (currency == null || currency.isBlank())
                ? "INR"
                : currency.trim().toUpperCase(Locale.ROOT);
        if (!SUPPORTED_CURRENCIES.contains(normalized)) {
            throw new BusinessException("Unsupported snapshot currency: " + normalized, HttpStatus.BAD_REQUEST);
        }
        return normalized;
    }

    private String resolveReason(String reason, UUID supersedesId) {
        if (reason != null && !reason.isBlank()) {
            return reason.trim();
        }
        return supersedesId != null
                ? "Replacement snapshot superseding " + supersedesId
                : "Scheduled point-in-time liability snapshot";
    }

    private String serializeEvidence(PopulationCompletenessReport report) {
        try {
            return objectMapper.writeValueAsString(report);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Failed to serialize population completeness report", ex);
        }
    }

    private PopulationCompletenessReport deserializeEvidence(String json) {
        try {
            return objectMapper.readValue(json, PopulationCompletenessReport.class);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Failed to deserialize population completeness report", ex);
        }
    }

    private void attachBaselineEvidence(
            UUID snapshotId,
            String currency,
            long watermark,
            PopulationCompletenessReport ev,
            long totalLiabilitiesMinor,
            UUID submittedBy) {
        saveEvidence(snapshotId, EvidenceType.ACCOUNT_REGISTRY_COMPARISON,
                "registry-check:" + snapshotId,
                "registry=" + ev.registryTotalAccounts() + ", included=" + ev.includedAccountsCount()
                        + ", missingMappings=" + ev.missingLedgerMappingAccountIds().size()
                        + ", duplicates=" + ev.duplicateAccountIds().size(),
                submittedBy);
        saveEvidence(snapshotId, EvidenceType.LEDGER_TRANSACTION_RECONCILIATION,
                "ledger-recon:" + snapshotId,
                "debitsEqualCredits=" + ev.debitsEqualCreditsAtWatermark()
                        + ", liabilitiesMatchLedger=" + ev.liabilitiesMatchLedgerAtWatermark()
                        + ", totalLiabilitiesMinor=" + totalLiabilitiesMinor,
                submittedBy);
        saveEvidence(snapshotId, EvidenceType.POPULATION_WATERMARK_PROOF,
                "watermark:" + watermark,
                "currency=" + currency + ", watermark=" + watermark
                        + ", zeroNonCompleted=" + ev.zeroNonCompletedEntriesAtWatermark(),
                submittedBy);
    }

    private void saveEvidence(
            UUID snapshotId,
            EvidenceType type,
            String reference,
            String summary,
            UUID submittedBy) {
        String digest;
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            digest = HEX.formatHex(md.digest((type.name() + "|" + reference + "|" + summary).getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
        auditEvidenceRepository.save(new AuditEvidence(
                UUID.randomUUID(), snapshotId, null, type, reference, digest, summary, submittedBy
        ));
    }

    private record EligibleAccountBalance(
            Account account,
            LedgerAccount ledgerAccount,
            long credits,
            long debits,
            long balance
    ) {
    }
}
