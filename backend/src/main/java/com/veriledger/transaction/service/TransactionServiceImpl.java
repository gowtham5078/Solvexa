package com.veriledger.transaction.service;

import com.veriledger.account.entity.Account;
import com.veriledger.account.entity.AccountStatus;
import com.veriledger.account.repository.AccountRepository;
import com.veriledger.common.exception.BusinessException;
import com.veriledger.common.exception.ResourceNotFoundException;
import com.veriledger.identity.entity.Role;
import com.veriledger.identity.entity.User;
import com.veriledger.identity.repository.UserRepository;
import com.veriledger.ledger.entity.EntrySide;
import com.veriledger.ledger.entity.LedgerAccount;
import com.veriledger.ledger.entity.LedgerAccountStatus;
import com.veriledger.ledger.entity.LedgerAccountType;
import com.veriledger.ledger.entity.LedgerEntry;
import com.veriledger.ledger.repository.LedgerAccountRepository;
import com.veriledger.ledger.repository.LedgerEntryRepository;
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
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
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
    private final TransactionTemplate transactionTemplate;

    public TransactionServiceImpl(
            TransactionRepository transactionRepository,
            AccountRepository accountRepository,
            UserRepository userRepository,
            LedgerAccountRepository ledgerAccountRepository,
            LedgerEntryRepository ledgerEntryRepository,
            TransactionTemplate transactionTemplate) {
        this.transactionRepository = transactionRepository;
        this.accountRepository = accountRepository;
        this.userRepository = userRepository;
        this.ledgerAccountRepository = ledgerAccountRepository;
        this.ledgerEntryRepository = ledgerEntryRepository;
        this.transactionTemplate = transactionTemplate;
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

        ledgerEntryRepository.saveAll(List.of(
                new LedgerEntry(tx, bankCashLedger, EntrySide.DEBIT, amountMinor),
                new LedgerEntry(tx, customerLedger, EntrySide.CREDIT, amountMinor)
        ));

        log.info("Completed DEPOSIT tx={} account={} amountMinor={} currency={}",
                tx.getId(), account.getId(), amountMinor, currency);

        return new TransactionResponse(
                tx.getId(), tx.getTransactionType(), tx.getStatus(), tx.getAmountMinor(), tx.getCurrency(),
                tx.getIdempotencyKey(), initiator.getId(), null, null,
                account.getId(), account.getAccountNumber(), false, tx.getCreatedAt()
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
            throw new BusinessException(
                    "Insufficient balance: available " + availableBalance + " paise, requested " + amountMinor + " paise",
                    HttpStatus.UNPROCESSABLE_ENTITY
            );
        }

        FinancialTransaction tx = transactionRepository.save(new FinancialTransaction(
                initiator, idempotencyKey, TransactionType.WITHDRAWAL, amountMinor, currency, TransactionStatus.COMPLETED
        ));

        ledgerEntryRepository.saveAll(List.of(
                new LedgerEntry(tx, customerLedger, EntrySide.DEBIT, amountMinor),
                new LedgerEntry(tx, bankCashLedger, EntrySide.CREDIT, amountMinor)
        ));

        log.info("Completed WITHDRAWAL tx={} account={} amountMinor={} currency={}",
                tx.getId(), account.getId(), amountMinor, currency);

        return new TransactionResponse(
                tx.getId(), tx.getTransactionType(), tx.getStatus(), tx.getAmountMinor(), tx.getCurrency(),
                tx.getIdempotencyKey(), initiator.getId(), account.getId(), account.getAccountNumber(),
                null, null, false, tx.getCreatedAt()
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
        Account sourceAccount = findActiveAccount(sourceAccountId, "Source account not found");
        enforceOwnershipOrAdmin(sourceAccount, userId, role);
        enforceCurrencyMatch(sourceAccount, currency);

        Account destinationAccount = findActiveAccount(destinationAccountId, "Destination account not found");
        enforceCurrencyMatch(destinationAccount, currency);

        LedgerAccount sourceLedger = findCustomerLedgerAccount(sourceAccount.getId());
        LedgerAccount destinationLedger = findCustomerLedgerAccount(destinationAccount.getId());
        lockLedgerAccountsInDeterministicOrder(sourceLedger.getId(), destinationLedger.getId());

        long availableBalance = ledgerEntryRepository.calculateLiabilityBalanceMinor(sourceLedger.getId());
        if (availableBalance < amountMinor) {
            throw new BusinessException(
                    "Insufficient balance: available " + availableBalance + " paise, requested " + amountMinor + " paise",
                    HttpStatus.UNPROCESSABLE_ENTITY
            );
        }

        FinancialTransaction tx = transactionRepository.save(new FinancialTransaction(
                initiator, idempotencyKey, TransactionType.TRANSFER, amountMinor, currency, TransactionStatus.COMPLETED
        ));

        ledgerEntryRepository.saveAll(List.of(
                new LedgerEntry(tx, sourceLedger, EntrySide.DEBIT, amountMinor),
                new LedgerEntry(tx, destinationLedger, EntrySide.CREDIT, amountMinor)
        ));

        log.info("Completed TRANSFER tx={} from={} to={} amountMinor={} currency={}",
                tx.getId(), sourceAccount.getId(), destinationAccount.getId(), amountMinor, currency);

        return new TransactionResponse(
                tx.getId(), tx.getTransactionType(), tx.getStatus(), tx.getAmountMinor(), tx.getCurrency(),
                tx.getIdempotencyKey(), initiator.getId(), sourceAccount.getId(), sourceAccount.getAccountNumber(),
                destinationAccount.getId(), destinationAccount.getAccountNumber(), false, tx.getCreatedAt()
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
                tx.getCreatedAt()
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
        Account account = accountRepository.findWithUserById(accountId)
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

    private void lockLedgerAccountsInDeterministicOrder(UUID firstId, UUID secondId) {
        List<LedgerAccount> locked = ledgerAccountRepository.findAllByIdInOrderByIdAscForUpdate(List.of(firstId, secondId));
        if (locked.size() != 2) {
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
