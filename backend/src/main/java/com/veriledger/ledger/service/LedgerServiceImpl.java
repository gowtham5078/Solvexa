package com.veriledger.ledger.service;

import com.veriledger.account.entity.Account;
import com.veriledger.account.repository.AccountRepository;
import com.veriledger.audit.service.AuditService;
import com.veriledger.common.exception.BusinessException;
import com.veriledger.common.exception.ResourceNotFoundException;
import com.veriledger.common.response.PagedResponse;
import com.veriledger.events.model.KafkaTopics;
import com.veriledger.events.outbox.OutboxService;
import com.veriledger.identity.entity.Role;
import com.veriledger.identity.entity.User;
import com.veriledger.identity.repository.UserRepository;
import com.veriledger.ledger.dto.AccountBalanceResponse;
import com.veriledger.ledger.dto.AdminLedgerAccountResponse;
import com.veriledger.ledger.dto.DebitCreditTotalsResponse;
import com.veriledger.ledger.dto.JournalLine;
import com.veriledger.ledger.dto.LedgerEntryResponse;
import com.veriledger.ledger.dto.ReconciliationReportResponse;
import com.veriledger.ledger.dto.ReversalRequest;
import com.veriledger.ledger.dto.ReversalResponse;
import com.veriledger.ledger.entity.EntrySide;
import com.veriledger.ledger.entity.LedgerAccount;
import com.veriledger.ledger.entity.LedgerAccountStatus;
import com.veriledger.ledger.entity.LedgerAccountType;
import com.veriledger.ledger.entity.LedgerEntry;
import com.veriledger.ledger.repository.LedgerAccountRepository;
import com.veriledger.ledger.repository.LedgerEntryRepository;
import com.veriledger.redis.DashboardCacheInvalidator;
import com.veriledger.redis.RedisConfig;
import com.veriledger.transaction.dto.TransactionResponse;
import com.veriledger.transaction.entity.FinancialTransaction;
import com.veriledger.transaction.entity.TransactionStatus;
import com.veriledger.transaction.entity.TransactionType;
import com.veriledger.transaction.repository.TransactionRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
public class LedgerServiceImpl implements LedgerService {

    private static final Logger log = LoggerFactory.getLogger(LedgerServiceImpl.class);

    private final LedgerEntryRepository ledgerEntryRepository;
    private final LedgerAccountRepository ledgerAccountRepository;
    private final AccountRepository accountRepository;
    private final TransactionRepository transactionRepository;
    private final UserRepository userRepository;
    private final AuditService auditService;
    private final OutboxService outboxService;
    private final DashboardCacheInvalidator cacheInvalidator;
    private final TransactionTemplate transactionTemplate;

    public LedgerServiceImpl(
            LedgerEntryRepository ledgerEntryRepository,
            LedgerAccountRepository ledgerAccountRepository,
            AccountRepository accountRepository,
            TransactionRepository transactionRepository,
            UserRepository userRepository,
            AuditService auditService,
            OutboxService outboxService) {
        this(ledgerEntryRepository, ledgerAccountRepository, accountRepository,
                transactionRepository, userRepository, auditService, outboxService, null, null);
    }

    @Autowired
    public LedgerServiceImpl(
            LedgerEntryRepository ledgerEntryRepository,
            LedgerAccountRepository ledgerAccountRepository,
            AccountRepository accountRepository,
            TransactionRepository transactionRepository,
            UserRepository userRepository,
            AuditService auditService,
            OutboxService outboxService,
            DashboardCacheInvalidator cacheInvalidator,
            PlatformTransactionManager transactionManager) {
        this.ledgerEntryRepository = ledgerEntryRepository;
        this.ledgerAccountRepository = ledgerAccountRepository;
        this.accountRepository = accountRepository;
        this.transactionRepository = transactionRepository;
        this.userRepository = userRepository;
        this.auditService = auditService;
        this.outboxService = outboxService;
        this.cacheInvalidator = cacheInvalidator;
        this.transactionTemplate = transactionManager != null ? new TransactionTemplate(transactionManager) : null;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public List<LedgerEntry> postJournal(FinancialTransaction transaction, List<JournalLine> lines) {
        if (transaction == null || transaction.getId() == null) {
            throw new BusinessException("Journal posting requires a persisted transaction", HttpStatus.BAD_REQUEST);
        }
        if (lines == null || lines.size() < 2) {
            throw new BusinessException("A double-entry journal requires at least two lines", HttpStatus.BAD_REQUEST);
        }

        String txCurrency = normalizeCurrency(transaction.getCurrency());
        long totalDebits = 0L;
        long totalCredits = 0L;

        for (JournalLine line : lines) {
            if (line == null || line.ledgerAccount() == null || line.entrySide() == null) {
                throw new BusinessException("Journal line requires ledger account and entry side", HttpStatus.BAD_REQUEST);
            }
            if (line.amountMinor() <= 0) {
                throw new BusinessException("Journal entry amount must be greater than zero", HttpStatus.BAD_REQUEST);
            }
            LedgerAccount account = line.ledgerAccount();
            if (account.getStatus() != LedgerAccountStatus.ACTIVE) {
                throw new BusinessException(
                        "Ledger account " + account.getAccountName() + " is not active",
                        HttpStatus.UNPROCESSABLE_ENTITY
                );
            }
            if (!txCurrency.equals(account.getCurrency())) {
                throw new BusinessException(
                        "Currency mismatch on ledger account " + account.getAccountName()
                                + ": expected " + txCurrency + " but found " + account.getCurrency(),
                        HttpStatus.BAD_REQUEST
                );
            }

            try {
                if (line.entrySide() == EntrySide.DEBIT) {
                    totalDebits = Math.addExact(totalDebits, line.amountMinor());
                } else {
                    totalCredits = Math.addExact(totalCredits, line.amountMinor());
                }
            } catch (ArithmeticException ex) {
                throw new BusinessException("Journal total exceeds 64-bit integer range", HttpStatus.BAD_REQUEST);
            }
        }

        if (totalDebits <= 0 || totalDebits != totalCredits) {
            throw new BusinessException(
                    "Unbalanced journal rejected: total debits (" + totalDebits
                            + ") must equal total credits (" + totalCredits + ")",
                    HttpStatus.BAD_REQUEST
            );
        }

        Instant postedAt = transaction.getPostedAt() != null ? transaction.getPostedAt() : Instant.now();
        List<LedgerEntry> entries = new ArrayList<>(lines.size());
        for (JournalLine line : lines) {
            long seq = ledgerEntryRepository.nextLedgerSequence();
            entries.add(new LedgerEntry(
                    transaction,
                    line.ledgerAccount(),
                    line.entrySide(),
                    line.amountMinor(),
                    seq,
                    txCurrency,
                    postedAt
            ));
        }

        return ledgerEntryRepository.saveAll(entries);
    }

    @Override
    public void rejectEntryUpdate(UUID entryId) {
        throw new BusinessException(
                "Posted ledger entry " + entryId + " is immutable and cannot be updated; create a reversal instead",
                HttpStatus.CONFLICT
        );
    }

    @Override
    public void rejectEntryDeletion(UUID entryId) {
        throw new BusinessException(
                "Posted ledger entry " + entryId + " is immutable and cannot be deleted; create a reversal instead",
                HttpStatus.CONFLICT
        );
    }

    @Override
    @Transactional(readOnly = true)
    public AccountBalanceResponse getAccountBalance(UUID accountId, UUID requesterId, Role requesterRole) {
        Account account = accountRepository.findWithUserById(accountId)
                .orElseThrow(() -> new ResourceNotFoundException("Account not found"));

        boolean privileged = requesterRole == Role.ADMIN;
        if (!privileged && !account.getUser().getId().equals(requesterId)) {
            throw new BusinessException("You do not have permission to view this account balance", HttpStatus.FORBIDDEN);
        }

        LedgerAccount ledgerAccount = ledgerAccountRepository.findByOwnerAccountId(account.getId())
                .orElseThrow(() -> new IllegalStateException("Missing customer liability ledger account for " + accountId));

        return computeCustomerLiabilityBalance(account, ledgerAccount, Instant.now());
    }

    @Override
    @Transactional(readOnly = true)
    public List<AccountBalanceResponse> getCustomerLiabilities(String currency) {
        String normalizedCurrency = normalizeCurrency(currency);
        Instant calculatedAt = Instant.now();
        List<LedgerAccount> customerLedgers = ledgerAccountRepository
                .findAllByAccountTypeAndCurrencyOrderByCreatedAtAsc(
                        LedgerAccountType.CUSTOMER_DEPOSIT_LIABILITY, normalizedCurrency);

        return customerLedgers.stream()
                .map(la -> computeCustomerLiabilityBalance(la.getOwnerAccount(), la, calculatedAt))
                .collect(Collectors.toCollection(ArrayList::new));
    }

    @Override
    @Transactional(readOnly = true)
    public long getTotalCustomerLiabilitiesMinor(String currency) {
        String normalizedCurrency = normalizeCurrency(currency);
        return ledgerEntryRepository.sumLiabilityBalanceByTypeAndCurrency(
                LedgerAccountType.CUSTOMER_DEPOSIT_LIABILITY, normalizedCurrency);
    }

    @Override
    @Transactional(readOnly = true)
    public DebitCreditTotalsResponse getTotalDebitsAndCredits(String currency) {
        String normalizedCurrency = normalizeCurrency(currency);
        long debits = ledgerEntryRepository.sumAllByCurrencyAndEntrySide(normalizedCurrency, EntrySide.DEBIT);
        long credits = ledgerEntryRepository.sumAllByCurrencyAndEntrySide(normalizedCurrency, EntrySide.CREDIT);
        return new DebitCreditTotalsResponse(
                normalizedCurrency,
                debits,
                credits,
                debits == credits,
                Instant.now()
        );
    }

    @Override
    @Transactional(readOnly = true)
    @Cacheable(
            cacheNames = RedisConfig.CACHE_ADMIN_DASHBOARD,
            key = "'dashboard:admin:summary:' + (#currency == null || #currency.isBlank() ? 'INR' : #currency.trim().toUpperCase())"
    )
    public ReconciliationReportResponse reconcile(String currency) {
        String normalizedCurrency = normalizeCurrency(currency);
        Instant now = Instant.now();

        long globalDebits = ledgerEntryRepository.sumAllByCurrencyAndEntrySide(normalizedCurrency, EntrySide.DEBIT);
        long globalCredits = ledgerEntryRepository.sumAllByCurrencyAndEntrySide(normalizedCurrency, EntrySide.CREDIT);
        boolean debitsEqualCredits = globalDebits == globalCredits;

        long totalBankAssets = ledgerEntryRepository.sumAssetBalanceByTypeAndCurrency(
                LedgerAccountType.BANK_CASH_ASSET, normalizedCurrency);
        long totalLiabilities = ledgerEntryRepository.sumLiabilityBalanceByTypeAndCurrency(
                LedgerAccountType.CUSTOMER_DEPOSIT_LIABILITY, normalizedCurrency);

        List<AccountBalanceResponse> customerBalances = getCustomerLiabilities(normalizedCurrency);
        long sumOfIndividualBalances = customerBalances.stream()
                .mapToLong(AccountBalanceResponse::balanceMinor)
                .sum();

        boolean liabilitiesConsistent = totalLiabilities == sumOfIndividualBalances;
        boolean solvent = totalBankAssets >= totalLiabilities;

        return new ReconciliationReportResponse(
                normalizedCurrency,
                globalDebits,
                globalCredits,
                debitsEqualCredits,
                totalBankAssets,
                totalLiabilities,
                sumOfIndividualBalances,
                liabilitiesConsistent,
                solvent,
                customerBalances.size(),
                customerBalances,
                now
        );
    }

    @Override
    @Transactional(readOnly = true)
    public List<LedgerEntryResponse> getTransactionEntries(UUID transactionId, UUID requesterId, Role requesterRole) {
        transactionRepository.findById(transactionId)
                .orElseThrow(() -> new ResourceNotFoundException("Transaction not found"));

        List<LedgerEntry> entries = ledgerEntryRepository.findAllByTransactionIdOrderByCreatedAtAsc(transactionId);
        boolean privileged = requesterRole == Role.ADMIN;
        if (!privileged) {
            boolean ownsAnyInvolvedAccount = entries.stream()
                    .map(e -> e.getLedgerAccount().getOwnerAccount())
                    .filter(Objects::nonNull)
                    .anyMatch(owner -> owner.getUser().getId().equals(requesterId));
            if (!ownsAnyInvolvedAccount) {
                throw new BusinessException("You do not have permission to view these ledger entries", HttpStatus.FORBIDDEN);
            }
        }

        return entries.stream().map(LedgerEntryResponse::from).toList();
    }

    @Override
    public ReversalResponse reverseTransaction(UUID actorUserId, String idempotencyKeyHeader, ReversalRequest request) {
        String reversalKey = resolveReversalIdempotencyKey(idempotencyKeyHeader, request.idempotencyKey(), request.originalTransactionId());

        if (request.correctedAmountMinor() != null && request.correctedAmountMinor() <= 0) {
            throw new BusinessException("Corrected amount must be positive", HttpStatus.BAD_REQUEST);
        }

        try {
            if (transactionTemplate != null) {
                return transactionTemplate.execute(status -> executeReversalTransaction(actorUserId, reversalKey, request));
            }
            return executeReversalTransaction(actorUserId, reversalKey, request);
        } catch (DataIntegrityViolationException dup) {
            ReversalResponse replay = loadReversalReplayIfMatching(reversalKey, request);
            if (replay != null) {
                return replay;
            }
            throw dup;
        }
    }

    private ReversalResponse loadReversalReplayIfMatching(String reversalKey, ReversalRequest request) {
        var existingByKey = transactionRepository.findByIdempotencyKey(reversalKey);
        if (existingByKey.isEmpty()) {
            return null;
        }
        FinancialTransaction existingReversal = existingByKey.get();
        if (existingReversal.getTransactionType() != TransactionType.REVERSAL
                || !Objects.equals(existingReversal.getReversedTransactionId(), request.originalTransactionId())) {
            throw new BusinessException(
                    "Idempotency key has already been used for a different operation",
                    HttpStatus.CONFLICT
            );
        }
        FinancialTransaction originalTx = transactionRepository.findById(request.originalTransactionId())
                .orElseThrow(() -> new ResourceNotFoundException("Original transaction not found"));
        FinancialTransaction existingCorrection = transactionRepository
                .findByCorrectedFromTransactionId(originalTx.getId())
                .orElse(null);
        Long existingCorrectedAmount = existingCorrection != null ? existingCorrection.getAmountMinor() : null;
        if (!Objects.equals(existingCorrectedAmount, request.correctedAmountMinor())) {
            throw new BusinessException(
                    "Idempotency key has already been used with a different correction amount",
                    HttpStatus.CONFLICT
            );
        }
        return new ReversalResponse(
                mapTransaction(originalTx, false),
                mapTransaction(existingReversal, true),
                existingCorrection != null ? mapTransaction(existingCorrection, true) : null
        );
    }

    private ReversalResponse executeReversalTransaction(UUID actorUserId, String reversalKey, ReversalRequest request) {
        ReversalResponse existingReplay = loadReversalReplayIfMatching(reversalKey, request);
        if (existingReplay != null) {
            return existingReplay;
        }

        FinancialTransaction originalTx = transactionRepository.findById(request.originalTransactionId())
                .orElseThrow(() -> new ResourceNotFoundException("Original transaction not found"));

        if (originalTx.getStatus() != TransactionStatus.COMPLETED) {
            throw new BusinessException("Only completed transactions can be reversed", HttpStatus.UNPROCESSABLE_ENTITY);
        }
        if (originalTx.getTransactionType() == TransactionType.REVERSAL) {
            throw new BusinessException("A reversal transaction cannot itself be reversed", HttpStatus.UNPROCESSABLE_ENTITY);
        }
        if (transactionRepository.existsByReversedTransactionId(originalTx.getId())) {
            throw new BusinessException("Transaction " + originalTx.getId() + " has already been reversed", HttpStatus.CONFLICT);
        }

        User actor = userRepository.findById(actorUserId)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));

        List<LedgerEntry> originalEntries = ledgerEntryRepository.findAllByTransactionIdOrderByCreatedAtAsc(originalTx.getId());
        if (originalEntries.size() < 2) {
            throw new IllegalStateException("Original transaction has incomplete ledger entries");
        }

        // Lock all involved ledger accounts in deterministic ID order
        List<UUID> ledgerAccountIds = originalEntries.stream()
                .map(e -> e.getLedgerAccount().getId())
                .distinct()
                .sorted(Comparator.naturalOrder())
                .toList();
        List<LedgerAccount> lockedAccounts = ledgerAccountRepository.findAllByIdInOrderByIdAscForUpdate(ledgerAccountIds);
        if (lockedAccounts.size() != ledgerAccountIds.size()) {
            throw new IllegalStateException("Failed to lock all ledger accounts for reversal");
        }

        String trimmedReason = request.reason().trim();
        String reversalRef = "REVERSAL_OF:" + originalTx.getId() + " | " + trimmedReason;
        if (reversalRef.length() > 255) {
            reversalRef = reversalRef.substring(0, 255);
        }

        FinancialTransaction reversalTx = transactionRepository.saveAndFlush(new FinancialTransaction(
                actor,
                reversalKey,
                TransactionType.REVERSAL,
                originalTx.getAmountMinor(),
                originalTx.getCurrency(),
                TransactionStatus.COMPLETED,
                reversalRef,
                originalTx.getId(),
                null
        ));

        List<JournalLine> reversalLines = originalEntries.stream()
                .map(entry -> new JournalLine(
                        entry.getLedgerAccount(),
                        entry.getEntrySide() == EntrySide.DEBIT ? EntrySide.CREDIT : EntrySide.DEBIT,
                        entry.getAmountMinor()
                ))
                .toList();
        postJournal(reversalTx, reversalLines);

        FinancialTransaction correctedTx = null;
        if (request.correctedAmountMinor() != null) {
            if (originalEntries.size() != 2) {
                throw new BusinessException(
                        "Automatic corrected posting supports two-line transactions only",
                        HttpStatus.BAD_REQUEST
                );
            }
            String correctionKey = reversalKey + ":correction";
            String correctionRef = "CORRECTION_FOR:" + originalTx.getId() + " | " + trimmedReason;
            if (correctionRef.length() > 255) {
                correctionRef = correctionRef.substring(0, 255);
            }

            correctedTx = transactionRepository.saveAndFlush(new FinancialTransaction(
                    actor,
                    correctionKey,
                    originalTx.getTransactionType(),
                    request.correctedAmountMinor(),
                    originalTx.getCurrency(),
                    TransactionStatus.COMPLETED,
                    correctionRef,
                    null,
                    originalTx.getId()
            ));

            List<JournalLine> correctedLines = originalEntries.stream()
                    .map(entry -> new JournalLine(
                            entry.getLedgerAccount(),
                            entry.getEntrySide(),
                            request.correctedAmountMinor()
                    ))
                    .toList();
            postJournal(correctedTx, correctedLines);
        }

        // Ensure no affected customer liability account ends with a negative balance
        for (LedgerAccount ledgerAccount : lockedAccounts) {
            if (ledgerAccount.getAccountType() == LedgerAccountType.CUSTOMER_DEPOSIT_LIABILITY) {
                long resultingBalance = ledgerEntryRepository.calculateLiabilityBalanceMinor(ledgerAccount.getId());
                if (resultingBalance < 0) {
                    throw new BusinessException(
                            "Reversal rejected: resulting balance for account "
                                    + ledgerAccount.getAccountName() + " would be negative (" + resultingBalance + " paise)",
                            HttpStatus.UNPROCESSABLE_ENTITY
                    );
                }
            }
        }

        Map<String, Object> auditPayload = new LinkedHashMap<>();
        auditPayload.put("originalTransactionId", originalTx.getId());
        auditPayload.put("reversalTransactionId", reversalTx.getId());
        auditPayload.put("originalAmountMinor", originalTx.getAmountMinor());
        auditPayload.put("currency", originalTx.getCurrency());
        auditPayload.put("reason", trimmedReason);
        if (correctedTx != null) {
            auditPayload.put("correctedTransactionId", correctedTx.getId());
            auditPayload.put("correctedAmountMinor", correctedTx.getAmountMinor());
        }
        auditService.recordEvent(
                actorUserId,
                "LEDGER_REVERSAL_CREATED",
                "TRANSACTION",
                reversalTx.getId(),
                reversalKey,
                auditPayload
        );
        outboxService.enqueue(
                "TRANSACTION",
                reversalTx.getId(),
                "LEDGER_REVERSAL_CREATED",
                KafkaTopics.TRANSACTION_EVENTS,
                reversalTx.getId().toString(),
                reversalTx.getId(),
                reversalTx.getAmountMinor(),
                reversalTx.getCurrency(),
                auditPayload
        );
        if (correctedTx != null) {
            outboxService.enqueue(
                    "TRANSACTION",
                    correctedTx.getId(),
                    "TRANSACTION_COMPLETED",
                    KafkaTopics.TRANSACTION_EVENTS,
                    correctedTx.getId().toString(),
                    correctedTx.getId(),
                    correctedTx.getAmountMinor(),
                    correctedTx.getCurrency(),
                    Map.of("correctedFromTransactionId", originalTx.getId().toString())
            );
        }

        log.info("Created reversal tx={} for originalTx={} correctedTx={}",
                reversalTx.getId(), originalTx.getId(), correctedTx != null ? correctedTx.getId() : "none");

        if (cacheInvalidator != null) {
            cacheInvalidator.evictAdminDashboardAfterCommit();
            for (LedgerAccount la : lockedAccounts) {
                if (la.getOwnerAccount() != null && la.getOwnerAccount().getUser() != null) {
                    cacheInvalidator.evictCustomerDashboardAfterCommit(la.getOwnerAccount().getUser().getId());
                }
            }
        }

        return new ReversalResponse(
                mapTransaction(originalTx, false),
                mapTransaction(reversalTx, false),
                correctedTx != null ? mapTransaction(correctedTx, false) : null
        );
    }

    private AccountBalanceResponse computeCustomerLiabilityBalance(
            Account ownerAccount,
            LedgerAccount ledgerAccount,
            Instant calculatedAt) {
        long credits = ledgerEntryRepository.sumByLedgerAccountIdAndEntrySide(ledgerAccount.getId(), EntrySide.CREDIT);
        long debits = ledgerEntryRepository.sumByLedgerAccountIdAndEntrySide(ledgerAccount.getId(), EntrySide.DEBIT);
        long balance = credits - debits;

        return new AccountBalanceResponse(
                ownerAccount != null ? ownerAccount.getId() : null,
                ownerAccount != null ? ownerAccount.getAccountNumber() : ledgerAccount.getAccountName(),
                ledgerAccount.getId(),
                ledgerAccount.getCurrency(),
                credits,
                debits,
                balance,
                calculatedAt
        );
    }

    private TransactionResponse mapTransaction(FinancialTransaction tx, boolean idempotentReplay) {
        List<LedgerEntry> entries = ledgerEntryRepository.findAllByTransactionIdOrderByCreatedAtAsc(tx.getId());
        Account sourceAccount = null;
        Account destinationAccount = null;
        for (LedgerEntry entry : entries) {
            Account owner = entry.getLedgerAccount().getOwnerAccount();
            if (owner == null) {
                continue;
            }
            if (entry.getEntrySide() == EntrySide.DEBIT) {
                sourceAccount = owner;
            } else if (entry.getEntrySide() == EntrySide.CREDIT) {
                destinationAccount = owner;
            }
        }
        return new TransactionResponse(
                tx.getId(),
                tx.getTransactionType(),
                tx.getStatus(),
                tx.getAmountMinor(),
                tx.getCurrency(),
                tx.getIdempotencyKey(),
                tx.getInitiatedBy().getId(),
                sourceAccount != null ? sourceAccount.getId() : null,
                sourceAccount != null ? sourceAccount.getAccountNumber() : null,
                destinationAccount != null ? destinationAccount.getId() : null,
                destinationAccount != null ? destinationAccount.getAccountNumber() : null,
                idempotentReplay,
                tx.getCreatedAt(),
                tx.getReferenceInfo(),
                tx.getReversedTransactionId(),
                tx.getCorrectedFromTransactionId(),
                tx.getPostedAt()
        );
    }

    private String normalizeCurrency(String currency) {
        if (currency == null || currency.isBlank()) {
            return "INR";
        }
        return currency.trim().toUpperCase(Locale.ROOT);
    }

    private String resolveReversalIdempotencyKey(String headerKey, String bodyKey, UUID originalTransactionId) {
        String normalizedHeader = headerKey != null && !headerKey.isBlank() ? headerKey.trim() : null;
        String normalizedBody = bodyKey != null && !bodyKey.isBlank() ? bodyKey.trim() : null;
        if (normalizedHeader != null && normalizedBody != null && !normalizedHeader.equals(normalizedBody)) {
            throw new BusinessException("Conflicting idempotency keys in header and body", HttpStatus.BAD_REQUEST);
        }
        String resolved = normalizedHeader != null ? normalizedHeader : normalizedBody;
        if (resolved == null) {
            resolved = "rev-" + originalTransactionId;
        }
        if (resolved.length() > 115) {
            throw new BusinessException("Idempotency-Key for reversal must not exceed 115 characters", HttpStatus.BAD_REQUEST);
        }
        return resolved;
    }

    @Override
    @Transactional(readOnly = true)
    public List<AdminLedgerAccountResponse> getAdminLedgerAccounts(String currency) {
        String normalized = normalizeCurrency(currency);
        List<LedgerAccount> all = ledgerAccountRepository.findAll().stream()
                .filter(la -> normalized.equalsIgnoreCase(la.getCurrency()))
                .sorted(Comparator.comparing(LedgerAccount::getAccountType).thenComparing(LedgerAccount::getCreatedAt))
                .toList();

        List<AdminLedgerAccountResponse> result = new ArrayList<>();
        for (LedgerAccount la : all) {
            long debits = ledgerEntryRepository.sumByLedgerAccountIdAndEntrySide(la.getId(), EntrySide.DEBIT);
            long credits = ledgerEntryRepository.sumByLedgerAccountIdAndEntrySide(la.getId(), EntrySide.CREDIT);
            long balance = la.getAccountType() == LedgerAccountType.BANK_CASH_ASSET
                    ? (debits - credits)
                    : (credits - debits);
            Account owner = la.getOwnerAccount();
            result.add(new AdminLedgerAccountResponse(
                    la.getId(),
                    la.getAccountName(),
                    la.getAccountType(),
                    owner != null ? owner.getId() : null,
                    owner != null ? owner.getAccountNumber() : null,
                    owner != null && owner.getUser() != null ? owner.getUser().getName() : "System",
                    la.getCurrency(),
                    la.getStatus(),
                    debits,
                    credits,
                    balance,
                    la.getCreatedAt()
            ));
        }
        return result;
    }

    @Override
    @Transactional(readOnly = true)
    public PagedResponse<LedgerEntryResponse> getLedgerEntriesPaged(
            UUID ledgerAccountId,
            EntrySide side,
            UUID transactionId,
            int page,
            int size) {
        int safePage = Math.max(0, page);
        int safeSize = Math.min(100, Math.max(1, size));
        org.springframework.data.jpa.domain.Specification<LedgerEntry> spec = (root, query, cb) -> {
            List<jakarta.persistence.criteria.Predicate> predicates = new java.util.ArrayList<>();
            if (ledgerAccountId != null) {
                predicates.add(cb.equal(root.get("ledgerAccount").get("id"), ledgerAccountId));
            }
            if (side != null) {
                predicates.add(cb.equal(root.get("entrySide"), side));
            }
            if (transactionId != null) {
                predicates.add(cb.equal(root.get("transaction").get("id"), transactionId));
            }
            return cb.and(predicates.toArray(new jakarta.persistence.criteria.Predicate[0]));
        };
        var pageable = org.springframework.data.domain.PageRequest.of(
                safePage,
                safeSize,
                org.springframework.data.domain.Sort.by(
                        org.springframework.data.domain.Sort.Order.desc("createdAt"),
                        org.springframework.data.domain.Sort.Order.desc("ledgerSequence")));
        var entryPage = ledgerEntryRepository.findAll(spec, pageable).map(LedgerEntryResponse::from);
        return PagedResponse.from(entryPage);
    }
}
