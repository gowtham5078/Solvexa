package com.veriledger.transaction.service;

import com.veriledger.account.entity.Account;
import com.veriledger.account.entity.AccountStatus;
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
import com.veriledger.ledger.dto.JournalLine;
import com.veriledger.ledger.entity.EntrySide;
import com.veriledger.ledger.entity.LedgerAccount;
import com.veriledger.ledger.entity.LedgerAccountStatus;
import com.veriledger.ledger.entity.LedgerAccountType;
import com.veriledger.ledger.entity.LedgerEntry;
import com.veriledger.ledger.repository.LedgerAccountRepository;
import com.veriledger.ledger.repository.LedgerEntryRepository;
import com.veriledger.ledger.service.LedgerService;
import com.veriledger.redis.DashboardCacheInvalidator;
import com.veriledger.transaction.dto.CustomerTransactionSummaryResponse;
import com.veriledger.transaction.dto.DepositRequest;
import com.veriledger.transaction.dto.TransactionResponse;
import com.veriledger.transaction.dto.TransferRequest;
import com.veriledger.transaction.dto.WithdrawalRequest;
import com.veriledger.transaction.entity.FinancialTransaction;
import com.veriledger.transaction.entity.TransactionStatus;
import com.veriledger.transaction.entity.TransactionType;
import com.veriledger.transaction.repository.TransactionRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.stream.Collectors;

@Service
public class TransactionServiceImpl implements TransactionService {

    private static final Logger log = LoggerFactory.getLogger(TransactionServiceImpl.class);
    private static final int MAX_IDEMPOTENCY_KEY_LENGTH = 128;

    private final TransactionRepository transactionRepository;
    private final AccountRepository accountRepository;
    private final UserRepository userRepository;
    private final LedgerAccountRepository ledgerAccountRepository;
    private final LedgerEntryRepository ledgerEntryRepository;
    private final LedgerService ledgerService;
    private final AuditService auditService;
    private final OutboxService outboxService;
    private final TransactionTemplate transactionTemplate;
    private final DashboardCacheInvalidator cacheInvalidator;

    public TransactionServiceImpl(
            TransactionRepository transactionRepository,
            AccountRepository accountRepository,
            UserRepository userRepository,
            LedgerAccountRepository ledgerAccountRepository,
            LedgerEntryRepository ledgerEntryRepository,
            LedgerService ledgerService,
            AuditService auditService,
            OutboxService outboxService,
            TransactionTemplate transactionTemplate,
            DashboardCacheInvalidator cacheInvalidator) {
        this.transactionRepository = transactionRepository;
        this.accountRepository = accountRepository;
        this.userRepository = userRepository;
        this.ledgerAccountRepository = ledgerAccountRepository;
        this.ledgerEntryRepository = ledgerEntryRepository;
        this.ledgerService = ledgerService;
        this.auditService = auditService;
        this.outboxService = outboxService;
        this.transactionTemplate = transactionTemplate;
        this.cacheInvalidator = cacheInvalidator;
    }

    @Override
    public TransactionResponse deposit(UUID userId, Role role, String idempotencyKeyHeader, DepositRequest request) {
        String idempotencyKey = resolveIdempotencyKey(idempotencyKeyHeader, request.idempotencyKey());
        String currency = normalizeCurrency(request.currency());
        long amountMinor = requirePositiveAmount(request.amountMinor());

        ExpectedOperation expected = new ExpectedOperation(
                userId, TransactionType.DEPOSIT, amountMinor, currency, null, request.accountId()
        );

        return executeIdempotently(idempotencyKey, expected, () ->
                performDeposit(userId, role, idempotencyKey, request.accountId(), amountMinor, currency)
        );
    }

    @Override
    public TransactionResponse withdraw(UUID userId, Role role, String idempotencyKeyHeader, WithdrawalRequest request) {
        String idempotencyKey = resolveIdempotencyKey(idempotencyKeyHeader, request.idempotencyKey());
        String currency = normalizeCurrency(request.currency());
        long amountMinor = requirePositiveAmount(request.amountMinor());

        ExpectedOperation expected = new ExpectedOperation(
                userId, TransactionType.WITHDRAWAL, amountMinor, currency, request.accountId(), null
        );

        return executeIdempotently(idempotencyKey, expected, () ->
                performWithdrawal(userId, role, idempotencyKey, request.accountId(), amountMinor, currency)
        );
    }

    @Override
    public TransactionResponse transfer(UUID userId, Role role, String idempotencyKeyHeader, TransferRequest request) {
        String idempotencyKey = resolveIdempotencyKey(idempotencyKeyHeader, request.idempotencyKey());
        String currency = normalizeCurrency(request.currency());
        long amountMinor = requirePositiveAmount(request.amountMinor());
        UUID destinationAccountId = resolveDestinationAccountId(request);

        ExpectedOperation expected = new ExpectedOperation(
                userId, TransactionType.TRANSFER, amountMinor, currency, request.sourceAccountId(), destinationAccountId
        );

        return executeIdempotently(idempotencyKey, expected, () ->
                performTransfer(userId, role, idempotencyKey, request.sourceAccountId(), destinationAccountId, amountMinor, currency)
        );
    }

    @Override
    @Transactional(readOnly = true)
    public List<TransactionResponse> getMyTransactions(UUID userId) {
        List<UUID> txIds = ledgerEntryRepository.findDistinctTransactionIdsByUserId(userId);
        if (txIds.isEmpty()) {
            return List.of();
        }
        List<FinancialTransaction> transactions = transactionRepository.findAllByIdInOrderByCreatedAtDesc(txIds);
        return buildTransactionResponses(transactions);
    }

    @Override
    @Transactional(readOnly = true)
    public List<TransactionResponse> getAccountTransactions(UUID accountId, UUID requesterId, Role requesterRole) {
        Account account = accountRepository.findWithUserById(accountId)
                .orElseThrow(() -> new ResourceNotFoundException("Account not found"));
        enforceOwnershipOrAdmin(account, requesterId, requesterRole);

        List<UUID> txIds = ledgerEntryRepository.findDistinctTransactionIdsByAccountId(accountId);
        if (txIds.isEmpty()) {
            return List.of();
        }
        List<FinancialTransaction> transactions = transactionRepository.findAllByIdInOrderByCreatedAtDesc(txIds);
        return buildTransactionResponses(transactions);
    }

    @Override
    @Transactional(readOnly = true)
    public List<TransactionResponse> getAllTransactions() {
        List<FinancialTransaction> transactions = transactionRepository.findAllByOrderByCreatedAtDesc();
        return buildTransactionResponses(transactions);
    }

    @Override
    @Transactional(readOnly = true)
    public PagedResponse<TransactionResponse> getMyTransactionsPaged(
            UUID userId,
            UUID accountId,
            TransactionType type,
            TransactionStatus status,
            String search,
            int page,
            int size) {
        List<UUID> txIds;
        if (accountId != null) {
            Account account = accountRepository.findWithUserById(accountId)
                    .orElseThrow(() -> new ResourceNotFoundException("Account not found"));
            if (!account.getUser().getId().equals(userId)) {
                throw new BusinessException("You do not have permission to view transactions for this account",
                        HttpStatus.FORBIDDEN);
            }
            txIds = ledgerEntryRepository.findDistinctTransactionIdsByAccountId(accountId);
        } else {
            txIds = ledgerEntryRepository.findDistinctTransactionIdsByUserId(userId);
        }

        int safePage = Math.max(0, page);
        int safeSize = Math.min(100, Math.max(1, size));
        if (txIds.isEmpty()) {
            return PagedResponse.of(List.of(), safePage, safeSize, 0L);
        }

        Page<FinancialTransaction> txPage = transactionRepository.findAll(
                buildFilterSpec(txIds, type, status, search),
                PageRequest.of(safePage, safeSize, org.springframework.data.domain.Sort.by(
                        org.springframework.data.domain.Sort.Direction.DESC, "createdAt")));
        List<TransactionResponse> mapped = buildTransactionResponses(txPage.getContent());
        return PagedResponse.of(mapped, txPage.getNumber(), txPage.getSize(), txPage.getTotalElements());
    }

    @Override
    @Transactional(readOnly = true)
    public PagedResponse<TransactionResponse> getAllTransactionsPaged(
            TransactionType type,
            TransactionStatus status,
            String search,
            int page,
            int size) {
        int safePage = Math.max(0, page);
        int safeSize = Math.min(100, Math.max(1, size));
        Page<FinancialTransaction> txPage = transactionRepository.findAll(
                buildFilterSpec(null, type, status, search),
                PageRequest.of(safePage, safeSize, org.springframework.data.domain.Sort.by(
                        org.springframework.data.domain.Sort.Direction.DESC, "createdAt")));
        List<TransactionResponse> mapped = buildTransactionResponses(txPage.getContent());
        return PagedResponse.of(mapped, txPage.getNumber(), txPage.getSize(), txPage.getTotalElements());
    }

    private org.springframework.data.jpa.domain.Specification<FinancialTransaction> buildFilterSpec(
            List<UUID> allowedIds,
            TransactionType type,
            TransactionStatus status,
            String search) {
        return (root, query, cb) -> {
            List<jakarta.persistence.criteria.Predicate> predicates = new ArrayList<>();
            if (allowedIds != null) {
                predicates.add(root.get("id").in(allowedIds));
            }
            if (type != null) {
                predicates.add(cb.equal(root.get("transactionType"), type));
            }
            if (status != null) {
                predicates.add(cb.equal(root.get("status"), status));
            }
            String pattern = normalizeSearchPattern(search);
            if (pattern != null) {
                predicates.add(cb.or(
                        cb.like(cb.lower(root.get("idempotencyKey")), pattern),
                        cb.like(cb.lower(cb.coalesce(root.get("referenceInfo"), "")), pattern),
                        cb.like(cb.lower(root.get("initiatedBy").get("email")), pattern)
                ));
            }
            return cb.and(predicates.toArray(new jakarta.persistence.criteria.Predicate[0]));
        };
    }

    @Override
    @Transactional(readOnly = true)
    public CustomerTransactionSummaryResponse getCustomerSummary(UUID userId, int months) {
        int safeMonths = Math.min(12, Math.max(1, months));
        List<Account> accounts = accountRepository.findAllByUserIdOrderByCreatedAtDesc(userId);
        int activeCount = (int) accounts.stream().filter(a -> a.getStatus() == AccountStatus.ACTIVE).count();
        Set<UUID> myAccountIds = accounts.stream().map(Account::getId).collect(Collectors.toSet());

        long totalBalanceMinor = 0L;
        if (!accounts.isEmpty()) {
            List<LedgerAccount> ledgers = ledgerAccountRepository.findAllByOwnerAccountIdIn(myAccountIds);
            for (LedgerAccount la : ledgers) {
                totalBalanceMinor = Math.addExact(totalBalanceMinor,
                        ledgerEntryRepository.calculateLiabilityBalanceMinor(la.getId()));
            }
        }

        List<TransactionResponse> myTxs = getMyTransactions(userId);
        YearMonth currentYm = YearMonth.now(ZoneOffset.UTC);
        Map<String, long[]> buckets = new LinkedHashMap<>();
        for (int i = safeMonths - 1; i >= 0; i--) {
            YearMonth ym = currentYm.minusMonths(i);
            buckets.put(ym.toString(), new long[4]); // 0:dep, 1:wdr, 2:tIn, 3:tOut
        }

        String currentMonthKey = currentYm.toString();
        long monthlyDeposits = 0L;
        long monthlyWithdrawals = 0L;

        for (TransactionResponse tx : myTxs) {
            if (tx.status() != TransactionStatus.COMPLETED) {
                continue;
            }
            YearMonth txYm = YearMonth.from(tx.createdAt().atOffset(ZoneOffset.UTC));
            String key = txYm.toString();
            long[] bucket = buckets.get(key);

            if (tx.transactionType() == TransactionType.DEPOSIT) {
                if (bucket != null) {
                    bucket[0] += tx.amountMinor();
                }
                if (currentMonthKey.equals(key)) {
                    monthlyDeposits += tx.amountMinor();
                }
            } else if (tx.transactionType() == TransactionType.WITHDRAWAL) {
                if (bucket != null) {
                    bucket[1] += tx.amountMinor();
                }
                if (currentMonthKey.equals(key)) {
                    monthlyWithdrawals += tx.amountMinor();
                }
            } else if (tx.transactionType() == TransactionType.TRANSFER) {
                boolean sentFromMe = tx.sourceAccountId() != null && myAccountIds.contains(tx.sourceAccountId());
                boolean receivedByMe = tx.destinationAccountId() != null && myAccountIds.contains(tx.destinationAccountId());
                if (bucket != null) {
                    if (receivedByMe) {
                        bucket[2] += tx.amountMinor();
                    }
                    if (sentFromMe) {
                        bucket[3] += tx.amountMinor();
                    }
                }
            }
        }

        List<CustomerTransactionSummaryResponse.MonthlyFlowBucket> monthlyList = new ArrayList<>();
        buckets.forEach((m, vals) -> monthlyList.add(
                new CustomerTransactionSummaryResponse.MonthlyFlowBucket(m, vals[0], vals[1], vals[2], vals[3])
        ));

        return new CustomerTransactionSummaryResponse(
                totalBalanceMinor,
                activeCount,
                accounts.size(),
                myTxs.size(),
                monthlyDeposits,
                monthlyWithdrawals,
                monthlyList
        );
    }

    private String normalizeSearchPattern(String search) {
        if (search == null || search.isBlank()) {
            return null;
        }
        return "%" + search.trim().toLowerCase(Locale.ROOT) + "%";
    }

    private TransactionResponse executeIdempotently(
            String idempotencyKey,
            ExpectedOperation expected,
            Supplier<TransactionResponse> work) {
        Optional<TransactionResponse> existing = lookupMatchingReplay(idempotencyKey, expected);
        if (existing.isPresent()) {
            return existing.get();
        }

        try {
            return transactionTemplate.execute(status -> {
                Optional<TransactionResponse> replayInsideTx = lookupMatchingReplay(idempotencyKey, expected);
                return replayInsideTx.orElseGet(work);
            });
        } catch (DataIntegrityViolationException ex) {
            Optional<TransactionResponse> concurrentReplay = lookupMatchingReplay(idempotencyKey, expected);
            if (concurrentReplay.isPresent()) {
                return concurrentReplay.get();
            }
            throw ex;
        }
    }

    private TransactionResponse performDeposit(
            UUID userId,
            Role role,
            String idempotencyKey,
            UUID accountId,
            long amountMinor,
            String currency) {
        User initiator = findUser(userId);
        Account account = findActiveAccount(accountId, "Account not found");
        enforceOwnershipOrAdmin(account, userId, role);
        enforceCurrencyMatch(account, currency);

        LedgerAccount customerLedger = findCustomerLedgerAccount(account.getId());
        LedgerAccount bankCashLedger = findBankCashAssetLedgerAccount(currency);
        lockLedgerAccountsInDeterministicOrder(bankCashLedger.getId(), customerLedger.getId());

        FinancialTransaction tx = transactionRepository.save(new FinancialTransaction(
                initiator, idempotencyKey, TransactionType.DEPOSIT, amountMinor, currency, TransactionStatus.COMPLETED
        ));

        ledgerService.postJournal(tx, List.of(
                new JournalLine(bankCashLedger, EntrySide.DEBIT, amountMinor),
                new JournalLine(customerLedger, EntrySide.CREDIT, amountMinor)
        ));

        auditService.recordEvent(
                initiator.getId(),
                "DEPOSIT_POSTED",
                "TRANSACTION",
                tx.getId(),
                idempotencyKey,
                Map.of(
                        "accountId", account.getId(),
                        "accountNumber", account.getAccountNumber(),
                        "amountMinor", amountMinor,
                        "currency", currency
                )
        );
        enqueueTransactionOutboxEvents(tx, amountMinor, currency, Map.of(
                "transactionType", "DEPOSIT",
                "accountId", account.getId().toString()
        ));

        log.info("Completed DEPOSIT tx={} account={} amountMinor={} currency={}",
                tx.getId(), account.getId(), amountMinor, currency);
        cacheInvalidator.evictCustomerDashboardAfterCommit(account.getUser().getId());

        return new TransactionResponse(
                tx.getId(), tx.getTransactionType(), tx.getStatus(), tx.getAmountMinor(), tx.getCurrency(),
                tx.getIdempotencyKey(), initiator.getId(), null, null,
                account.getId(), account.getAccountNumber(), false, tx.getCreatedAt(),
                tx.getReferenceInfo(), tx.getReversedTransactionId(), tx.getCorrectedFromTransactionId(), tx.getPostedAt()
        );
    }

    private TransactionResponse performWithdrawal(
            UUID userId,
            Role role,
            String idempotencyKey,
            UUID accountId,
            long amountMinor,
            String currency) {
        User initiator = findUser(userId);
        Account account = findActiveAccount(accountId, "Account not found");
        enforceOwnershipOrAdmin(account, userId, role);
        enforceCurrencyMatch(account, currency);

        LedgerAccount customerLedger = findCustomerLedgerAccount(account.getId());
        LedgerAccount bankCashLedger = findBankCashAssetLedgerAccount(currency);
        lockLedgerAccountsInDeterministicOrder(customerLedger.getId(), bankCashLedger.getId());

        long availableBalance = ledgerEntryRepository.calculateLiabilityBalanceMinor(customerLedger.getId());
        if (availableBalance < amountMinor) {
            auditService.recordEventInNewTransaction(
                    initiator.getId(),
                    "WITHDRAWAL_REJECTED",
                    "ACCOUNT",
                    account.getId(),
                    idempotencyKey,
                    Map.of(
                            "availableBalanceMinor", availableBalance,
                            "requestedAmountMinor", amountMinor,
                            "currency", currency,
                            "reason", "INSUFFICIENT_BALANCE"
                    )
            );
            throw new BusinessException(
                    "Insufficient balance: available " + availableBalance + " paise, requested " + amountMinor + " paise",
                    HttpStatus.UNPROCESSABLE_ENTITY
            );
        }

        FinancialTransaction tx = transactionRepository.save(new FinancialTransaction(
                initiator, idempotencyKey, TransactionType.WITHDRAWAL, amountMinor, currency, TransactionStatus.COMPLETED
        ));

        ledgerService.postJournal(tx, List.of(
                new JournalLine(customerLedger, EntrySide.DEBIT, amountMinor),
                new JournalLine(bankCashLedger, EntrySide.CREDIT, amountMinor)
        ));

        auditService.recordEvent(
                initiator.getId(),
                "WITHDRAWAL_POSTED",
                "TRANSACTION",
                tx.getId(),
                idempotencyKey,
                Map.of(
                        "accountId", account.getId(),
                        "accountNumber", account.getAccountNumber(),
                        "amountMinor", amountMinor,
                        "currency", currency
                )
        );
        enqueueTransactionOutboxEvents(tx, amountMinor, currency, Map.of(
                "transactionType", "WITHDRAWAL",
                "accountId", account.getId().toString()
        ));

        log.info("Completed WITHDRAWAL tx={} account={} amountMinor={} currency={}",
                tx.getId(), account.getId(), amountMinor, currency);
        cacheInvalidator.evictCustomerDashboardAfterCommit(account.getUser().getId());

        return new TransactionResponse(
                tx.getId(), tx.getTransactionType(), tx.getStatus(), tx.getAmountMinor(), tx.getCurrency(),
                tx.getIdempotencyKey(), initiator.getId(), account.getId(), account.getAccountNumber(),
                null, null, false, tx.getCreatedAt(),
                tx.getReferenceInfo(), tx.getReversedTransactionId(), tx.getCorrectedFromTransactionId(), tx.getPostedAt()
        );
    }

    private TransactionResponse performTransfer(
            UUID userId,
            Role role,
            String idempotencyKey,
            UUID sourceAccountId,
            UUID destinationAccountId,
            long amountMinor,
            String currency) {
        if (sourceAccountId.equals(destinationAccountId)) {
            throw new BusinessException("Source and destination accounts must be different", HttpStatus.BAD_REQUEST);
        }

        User initiator = findUser(userId);
        Account firstLock = findActiveAccount(
                sourceAccountId.compareTo(destinationAccountId) <= 0 ? sourceAccountId : destinationAccountId,
                sourceAccountId.compareTo(destinationAccountId) <= 0 ? "Source account not found" : "Destination account not found"
        );
        Account secondLock = findActiveAccount(
                sourceAccountId.compareTo(destinationAccountId) <= 0 ? destinationAccountId : sourceAccountId,
                sourceAccountId.compareTo(destinationAccountId) <= 0 ? "Destination account not found" : "Source account not found"
        );
        Account sourceAccount = sourceAccountId.equals(firstLock.getId()) ? firstLock : secondLock;
        Account destinationAccount = destinationAccountId.equals(firstLock.getId()) ? firstLock : secondLock;
        enforceOwnershipOrAdmin(sourceAccount, userId, role);
        enforceCurrencyMatch(sourceAccount, currency);
        enforceCurrencyMatch(destinationAccount, currency);

        LedgerAccount sourceLedger = findCustomerLedgerAccount(sourceAccount.getId());
        LedgerAccount destinationLedger = findCustomerLedgerAccount(destinationAccount.getId());
        LedgerAccount bankCashLedger = findBankCashAssetLedgerAccount(currency);
        lockLedgerAccountsInDeterministicOrder(sourceLedger.getId(), destinationLedger.getId(), bankCashLedger.getId());

        long availableBalance = ledgerEntryRepository.calculateLiabilityBalanceMinor(sourceLedger.getId());
        if (availableBalance < amountMinor) {
            auditService.recordEventInNewTransaction(
                    initiator.getId(),
                    "TRANSFER_REJECTED",
                    "ACCOUNT",
                    sourceAccount.getId(),
                    idempotencyKey,
                    Map.of(
                            "destinationAccountId", destinationAccount.getId(),
                            "availableBalanceMinor", availableBalance,
                            "requestedAmountMinor", amountMinor,
                            "currency", currency,
                            "reason", "INSUFFICIENT_BALANCE"
                    )
            );
            throw new BusinessException(
                    "Insufficient balance: available " + availableBalance + " paise, requested " + amountMinor + " paise",
                    HttpStatus.UNPROCESSABLE_ENTITY
            );
        }

        FinancialTransaction tx = transactionRepository.save(new FinancialTransaction(
                initiator, idempotencyKey, TransactionType.TRANSFER, amountMinor, currency, TransactionStatus.COMPLETED
        ));

        ledgerService.postJournal(tx, List.of(
                new JournalLine(sourceLedger, EntrySide.DEBIT, amountMinor),
                new JournalLine(destinationLedger, EntrySide.CREDIT, amountMinor)
        ));

        auditService.recordEvent(
                initiator.getId(),
                "TRANSFER_POSTED",
                "TRANSACTION",
                tx.getId(),
                idempotencyKey,
                Map.of(
                        "sourceAccountId", sourceAccount.getId(),
                        "destinationAccountId", destinationAccount.getId(),
                        "amountMinor", amountMinor,
                        "currency", currency
                )
        );
        enqueueTransactionOutboxEvents(tx, amountMinor, currency, Map.of(
                "transactionType", "TRANSFER",
                "sourceAccountId", sourceAccount.getId().toString(),
                "destinationAccountId", destinationAccount.getId().toString()
        ));

        log.info("Completed TRANSFER tx={} from={} to={} amountMinor={} currency={}",
                tx.getId(), sourceAccount.getId(), destinationAccount.getId(), amountMinor, currency);
        cacheInvalidator.evictCustomerDashboardAfterCommit(sourceAccount.getUser().getId());
        cacheInvalidator.evictCustomerDashboardAfterCommit(destinationAccount.getUser().getId());

        return new TransactionResponse(
                tx.getId(), tx.getTransactionType(), tx.getStatus(), tx.getAmountMinor(), tx.getCurrency(),
                tx.getIdempotencyKey(), initiator.getId(), sourceAccount.getId(), sourceAccount.getAccountNumber(),
                destinationAccount.getId(), destinationAccount.getAccountNumber(), false, tx.getCreatedAt(),
                tx.getReferenceInfo(), tx.getReversedTransactionId(), tx.getCorrectedFromTransactionId(), tx.getPostedAt()
        );
    }

    private Optional<TransactionResponse> lookupMatchingReplay(String idempotencyKey, ExpectedOperation expected) {
        return transactionTemplate.execute(status -> {
            Optional<FinancialTransaction> found = transactionRepository.findByIdempotencyKey(idempotencyKey);
            if (found.isEmpty()) {
                return Optional.empty();
            }
            FinancialTransaction tx = found.get();
            List<LedgerEntry> entries = ledgerEntryRepository.findAllByTransactionIdOrderByCreatedAtAsc(tx.getId());
            TransactionResponse mapped = mapToResponse(tx, entries, true);

            if (!tx.getInitiatedBy().getId().equals(expected.userId())
                    || tx.getTransactionType() != expected.type()
                    || tx.getAmountMinor() != expected.amountMinor()
                    || !tx.getCurrency().equals(expected.currency())
                    || !Objects.equals(mapped.sourceAccountId(), expected.sourceAccountId())
                    || !Objects.equals(mapped.destinationAccountId(), expected.destinationAccountId())) {
                throw new BusinessException(
                        "Idempotency key has already been used for a different transaction request",
                        HttpStatus.CONFLICT
                );
            }
            return Optional.of(mapped);
        });
    }

    private List<TransactionResponse> buildTransactionResponses(List<FinancialTransaction> transactions) {
        if (transactions.isEmpty()) {
            return List.of();
        }
        List<UUID> txIds = transactions.stream().map(FinancialTransaction::getId).toList();
        Map<UUID, List<LedgerEntry>> entriesByTxId = ledgerEntryRepository
                .findAllByTransactionIdInOrderByCreatedAtAsc(txIds)
                .stream()
                .collect(Collectors.groupingBy(e -> e.getTransaction().getId()));

        return transactions.stream()
                .map(tx -> mapToResponse(tx, entriesByTxId.getOrDefault(tx.getId(), List.of()), false))
                .toList();
    }

    private TransactionResponse mapToResponse(
            FinancialTransaction tx,
            List<LedgerEntry> entries,
            boolean idempotentReplay) {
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

    private UUID resolveDestinationAccountId(TransferRequest request) {
        UUID byId = request.destinationAccountId();
        String byNumber = request.destinationAccountNumber() != null
                ? request.destinationAccountNumber().trim().toUpperCase(Locale.ROOT)
                : null;

        if (byId == null && (byNumber == null || byNumber.isEmpty())) {
            throw new BusinessException("Destination account ID or account number is required", HttpStatus.BAD_REQUEST);
        }

        if (byNumber != null && !byNumber.isEmpty()) {
            Account foundByNumber = accountRepository.findByAccountNumber(byNumber)
                    .orElseThrow(() -> new ResourceNotFoundException("Destination account not found"));
            if (byId != null && !foundByNumber.getId().equals(byId)) {
                throw new BusinessException("Destination account ID and account number do not match", HttpStatus.BAD_REQUEST);
            }
            return foundByNumber.getId();
        }
        return byId;
    }

    private User findUser(UUID userId) {
        return userRepository.findById(userId)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));
    }

    private Account findActiveAccount(UUID accountId, String notFoundMessage) {
        Account account = accountRepository.findWithUserByIdForUpdate(accountId)
                .orElseThrow(() -> new ResourceNotFoundException(notFoundMessage));
        if (account.getStatus() != AccountStatus.ACTIVE) {
            throw new BusinessException(
                    "Account " + account.getAccountNumber() + " is not active",
                    HttpStatus.UNPROCESSABLE_ENTITY
            );
        }
        return account;
    }

    private LedgerAccount findCustomerLedgerAccount(UUID accountId) {
        return ledgerAccountRepository.findByOwnerAccountId(accountId)
                .orElseThrow(() -> new IllegalStateException("Missing customer liability ledger account for " + accountId));
    }

    private LedgerAccount findBankCashAssetLedgerAccount(String currency) {
        return ledgerAccountRepository.findByAccountTypeAndCurrencyAndOwnerAccountIsNull(
                        LedgerAccountType.BANK_CASH_ASSET, currency)
                .orElseThrow(() -> new BusinessException(
                        "System bank cash asset ledger account not configured for currency " + currency,
                        HttpStatus.BAD_REQUEST
                ));
    }

    private void lockLedgerAccountsInDeterministicOrder(UUID... ledgerIds) {
        List<UUID> distinctIds = java.util.Arrays.stream(ledgerIds).distinct().toList();
        List<LedgerAccount> locked = ledgerAccountRepository.findAllByIdInOrderByIdAscForUpdate(distinctIds);
        if (locked.size() != distinctIds.size()) {
            throw new IllegalStateException("Failed to lock required ledger accounts");
        }
        for (LedgerAccount ledgerAccount : locked) {
            if (ledgerAccount.getStatus() != LedgerAccountStatus.ACTIVE) {
                throw new BusinessException("Ledger account is inactive", HttpStatus.UNPROCESSABLE_ENTITY);
            }
        }
    }

    private void enforceOwnershipOrAdmin(Account account, UUID requesterId, Role requesterRole) {
        if (requesterRole != Role.ADMIN && !account.getUser().getId().equals(requesterId)) {
            throw new BusinessException("You do not have permission to transact on this account", HttpStatus.FORBIDDEN);
        }
    }

    private void enforceCurrencyMatch(Account account, String currency) {
        if (!account.getCurrency().equals(currency)) {
            throw new BusinessException(
                    "Currency mismatch: account currency is " + account.getCurrency() + " but request was " + currency,
                    HttpStatus.BAD_REQUEST
            );
        }
    }

    private long requirePositiveAmount(Long amountMinor) {
        if (amountMinor == null || amountMinor <= 0) {
            throw new BusinessException("Amount must be greater than zero", HttpStatus.BAD_REQUEST);
        }
        return amountMinor;
    }

    private String normalizeCurrency(String currency) {
        if (currency == null || currency.isBlank()) {
            throw new BusinessException("Currency is required", HttpStatus.BAD_REQUEST);
        }
        return currency.trim().toUpperCase(Locale.ROOT);
    }

    private String resolveIdempotencyKey(String headerKey, String bodyKey) {
        String normalizedHeader = headerKey != null && !headerKey.isBlank() ? headerKey.trim() : null;
        String normalizedBody = bodyKey != null && !bodyKey.isBlank() ? bodyKey.trim() : null;

        if (normalizedHeader != null && normalizedBody != null && !normalizedHeader.equals(normalizedBody)) {
            throw new BusinessException("Conflicting idempotency keys in header and body", HttpStatus.BAD_REQUEST);
        }

        String resolved = normalizedHeader != null ? normalizedHeader : normalizedBody;
        if (resolved == null) {
            throw new BusinessException("Idempotency-Key is required", HttpStatus.BAD_REQUEST);
        }
        if (resolved.length() > MAX_IDEMPOTENCY_KEY_LENGTH) {
            throw new BusinessException(
                    "Idempotency-Key must not exceed " + MAX_IDEMPOTENCY_KEY_LENGTH + " characters",
                    HttpStatus.BAD_REQUEST
            );
        }
        return resolved;
    }

    private void enqueueTransactionOutboxEvents(
            FinancialTransaction tx,
            long amountMinor,
            String currency,
            Map<String, Object> metadata) {
        outboxService.enqueue(
                "TRANSACTION",
                tx.getId(),
                "TRANSACTION_COMPLETED",
                KafkaTopics.TRANSACTION_EVENTS,
                tx.getId().toString(),
                tx.getId(),
                amountMinor,
                currency,
                metadata
        );
        outboxService.enqueue(
                "LEDGER",
                tx.getId(),
                "LEDGER_POSTED",
                KafkaTopics.LEDGER_EVENTS,
                tx.getId().toString(),
                tx.getId(),
                amountMinor,
                currency,
                metadata
        );
    }

    private record ExpectedOperation(
            UUID userId,
            TransactionType type,
            long amountMinor,
            String currency,
            UUID sourceAccountId,
            UUID destinationAccountId
    ) {
    }
}
