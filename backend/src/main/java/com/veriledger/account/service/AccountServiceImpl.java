package com.veriledger.account.service;

import com.veriledger.account.dto.AccountResponse;
import com.veriledger.account.dto.AccountStatementResponse;
import com.veriledger.account.dto.CreateAccountRequest;
import com.veriledger.account.dto.UpdateAccountStatusRequest;
import com.veriledger.account.entity.Account;
import com.veriledger.account.entity.AccountStatus;
import com.veriledger.account.repository.AccountRepository;
import com.veriledger.audit.service.AuditService;
import com.veriledger.common.exception.BusinessException;
import com.veriledger.common.exception.ResourceNotFoundException;
import com.veriledger.identity.entity.Role;
import com.veriledger.identity.entity.User;
import com.veriledger.identity.repository.UserRepository;
import com.veriledger.ledger.dto.LedgerEntryResponse;
import com.veriledger.ledger.entity.EntrySide;
import com.veriledger.ledger.entity.LedgerAccount;
import com.veriledger.ledger.entity.LedgerAccountStatus;
import com.veriledger.ledger.entity.LedgerAccountType;
import com.veriledger.ledger.entity.LedgerEntry;
import com.veriledger.ledger.repository.LedgerAccountRepository;
import com.veriledger.ledger.repository.LedgerEntryRepository;
import com.veriledger.redis.DashboardCacheInvalidator;
import com.veriledger.redis.RedisConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
public class AccountServiceImpl implements AccountService {

    private static final Logger log = LoggerFactory.getLogger(AccountServiceImpl.class);
    private static final String DEFAULT_CURRENCY = "INR";
    private static final Set<String> SUPPORTED_CURRENCIES = Set.of("INR");
    private static final SecureRandom RANDOM = new SecureRandom();

    private final AccountRepository accountRepository;
    private final UserRepository userRepository;
    private final LedgerAccountRepository ledgerAccountRepository;
    private final LedgerEntryRepository ledgerEntryRepository;
    private final AuditService auditService;
    private final DashboardCacheInvalidator cacheInvalidator;

    public AccountServiceImpl(
            AccountRepository accountRepository,
            UserRepository userRepository,
            LedgerAccountRepository ledgerAccountRepository,
            AuditService auditService) {
        this(accountRepository, userRepository, ledgerAccountRepository, null, auditService, null);
    }

    @Autowired
    public AccountServiceImpl(
            AccountRepository accountRepository,
            UserRepository userRepository,
            LedgerAccountRepository ledgerAccountRepository,
            LedgerEntryRepository ledgerEntryRepository,
            AuditService auditService,
            DashboardCacheInvalidator cacheInvalidator) {
        this.accountRepository = accountRepository;
        this.userRepository = userRepository;
        this.ledgerAccountRepository = ledgerAccountRepository;
        this.ledgerEntryRepository = ledgerEntryRepository;
        this.auditService = auditService;
        this.cacheInvalidator = cacheInvalidator;
    }

    @Override
    @Transactional
    public AccountResponse createAccount(UUID userId, CreateAccountRequest request) {
        String currency = resolveCurrency(request != null ? request.currency() : null);
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));

        String accountNumber = generateUniqueAccountNumber();
        Account account = accountRepository.save(new Account(user, accountNumber, currency, AccountStatus.ACTIVE));

        LedgerAccount ledgerAccount = new LedgerAccount(
                "CUSTOMER_LIABILITY_" + accountNumber,
                LedgerAccountType.CUSTOMER_DEPOSIT_LIABILITY,
                account,
                currency,
                LedgerAccountStatus.ACTIVE
        );
        LedgerAccount savedLedgerAccount = ledgerAccountRepository.save(ledgerAccount);

        auditService.recordEvent(
                userId,
                "ACCOUNT_CREATED",
                "ACCOUNT",
                account.getId(),
                account.getId().toString(),
                Map.of(
                        "accountNumber", accountNumber,
                        "currency", currency,
                        "ledgerAccountId", savedLedgerAccount.getId()
                )
        );

        log.info("Created account id={} number={} for user={} with ledgerAccount={}",
                account.getId(), accountNumber, userId, savedLedgerAccount.getId());
        if (cacheInvalidator != null) {
            cacheInvalidator.evictCustomerDashboardAfterCommit(userId);
        }

        return AccountResponse.from(account, savedLedgerAccount.getId());
    }

    @Override
    @Transactional(readOnly = true)
    @Cacheable(cacheNames = RedisConfig.CACHE_CUSTOMER_DASHBOARD, key = "'dashboard:customer:' + #userId")
    public List<AccountResponse> getAccountsForUser(UUID userId) {
        List<Account> accounts = accountRepository.findAllByUserIdOrderByCreatedAtDesc(userId);
        return mapAccountsWithLedgerIds(accounts);
    }

    @Override
    @Transactional(readOnly = true)
    public AccountResponse getAccountById(UUID accountId, UUID requesterId, Role requesterRole) {
        Account account = accountRepository.findWithUserById(accountId)
                .orElseThrow(() -> new ResourceNotFoundException("Account not found"));

        boolean isAdmin = requesterRole == Role.ADMIN;
        boolean isOwner = account.getUser().getId().equals(requesterId);
        if (!isAdmin && !isOwner) {
            throw new BusinessException("You do not have permission to access this account", HttpStatus.FORBIDDEN);
        }

        UUID ledgerAccountId = ledgerAccountRepository.findByOwnerAccountId(account.getId())
                .map(LedgerAccount::getId)
                .orElse(null);

        return AccountResponse.from(account, ledgerAccountId);
    }

    @Override
    @Transactional(readOnly = true)
    @Cacheable(cacheNames = RedisConfig.CACHE_ADMIN_DASHBOARD, key = "'dashboard:admin:accounts'")
    public List<AccountResponse> getAllAccounts() {
        List<Account> accounts = accountRepository.findAllByOrderByCreatedAtDesc();
        return mapAccountsWithLedgerIds(accounts);
    }

    @Override
    @Transactional
    public AccountResponse updateAccountStatus(UUID adminId, UUID accountId, UpdateAccountStatusRequest request) {
        Account account = accountRepository.findWithUserByIdForUpdate(accountId)
                .orElseThrow(() -> new ResourceNotFoundException("Account not found"));
        LedgerAccount ledgerAccount = ledgerAccountRepository.findByOwnerAccountId(accountId)
                .orElseThrow(() -> new ResourceNotFoundException("Ledger account not found"));
        ledgerAccountRepository.findAllByIdInOrderByIdAscForUpdate(List.of(ledgerAccount.getId()));

        AccountStatus previous = account.getStatus();
        if (previous == AccountStatus.CLOSED && request.status() != AccountStatus.CLOSED) {
            throw new BusinessException("Closed accounts cannot be reopened", HttpStatus.UNPROCESSABLE_ENTITY);
        }
        if (request.status() == AccountStatus.CLOSED && ledgerEntryRepository != null) {
            long balance = ledgerEntryRepository.calculateLiabilityBalanceMinor(ledgerAccount.getId());
            if (balance != 0L) {
                throw new BusinessException("Account must have zero balance before closing (current: " + balance + ")",
                        HttpStatus.UNPROCESSABLE_ENTITY);
            }
            ledgerAccount.setStatus(LedgerAccountStatus.INACTIVE);
            ledgerAccountRepository.save(ledgerAccount);
        }

        account.setStatus(request.status());
        Account saved = accountRepository.save(account);

        auditService.recordEvent(
                adminId,
                "ACCOUNT_STATUS_CHANGED",
                "ACCOUNT",
                accountId,
                accountId.toString(),
                Map.of(
                        "previousStatus", previous.name(),
                        "newStatus", request.status().name(),
                        "reason", request.reason().trim()
                )
        );
        if (cacheInvalidator != null) {
            cacheInvalidator.evictCustomerDashboardAfterCommit(account.getUser().getId());
        }
        return AccountResponse.from(saved, ledgerAccount.getId());
    }

    @Override
    @Transactional(readOnly = true)
    public AccountStatementResponse getAccountStatement(
            UUID accountId,
            UUID requesterId,
            Role requesterRole,
            java.time.Instant from,
            java.time.Instant to) {
        Account account = accountRepository.findWithUserById(accountId)
                .orElseThrow(() -> new ResourceNotFoundException("Account not found"));
        boolean isAdmin = requesterRole == Role.ADMIN;
        boolean isOwner = account.getUser().getId().equals(requesterId);
        if (!isAdmin && !isOwner) {
            throw new BusinessException("You do not have permission to access this statement", HttpStatus.FORBIDDEN);
        }
        LedgerAccount ledgerAccount = ledgerAccountRepository.findByOwnerAccountId(accountId)
                .orElseThrow(() -> new ResourceNotFoundException("Ledger account not found"));

        java.time.Instant effectiveFrom = from != null ? from : java.time.Instant.EPOCH;
        java.time.Instant effectiveTo = to != null ? to : java.time.Instant.parse("2100-01-01T00:00:00Z");

        long openingBalance = (from != null && ledgerEntryRepository != null)
                ? ledgerEntryRepository.calculateLiabilityBalanceBefore(ledgerAccount.getId(), from)
                : 0L;

        List<LedgerEntry> entries = ledgerEntryRepository != null
                ? ledgerEntryRepository.findStatementEntries(ledgerAccount.getId(), effectiveFrom, effectiveTo)
                : List.of();

        long credits = entries.stream()
                .filter(e -> e.getEntrySide() == EntrySide.CREDIT)
                .mapToLong(LedgerEntry::getAmountMinor)
                .reduce(0L, Math::addExact);
        long debits = entries.stream()
                .filter(e -> e.getEntrySide() == EntrySide.DEBIT)
                .mapToLong(LedgerEntry::getAmountMinor)
                .reduce(0L, Math::addExact);
        long closingBalance = Math.subtractExact(Math.addExact(openingBalance, credits), debits);

        List<LedgerEntryResponse> mapped = entries.stream().map(LedgerEntryResponse::from).toList();
        return new AccountStatementResponse(
                account.getId(),
                account.getAccountNumber(),
                account.getCurrency(),
                from,
                to,
                openingBalance,
                closingBalance,
                credits,
                debits,
                mapped.size(),
                mapped
        );
    }

    private List<AccountResponse> mapAccountsWithLedgerIds(List<Account> accounts) {
        if (accounts.isEmpty()) {
            return new ArrayList<>();
        }
        List<UUID> accountIds = accounts.stream().map(Account::getId).toList();
        Map<UUID, UUID> ledgerIdByAccountId = ledgerAccountRepository.findAllByOwnerAccountIdIn(accountIds)
                .stream()
                .collect(Collectors.toMap(
                        la -> la.getOwnerAccount().getId(),
                        LedgerAccount::getId
                ));

        return accounts.stream()
                .map(account -> AccountResponse.from(account, ledgerIdByAccountId.get(account.getId())))
                .collect(Collectors.toCollection(ArrayList::new));
    }

    private String resolveCurrency(String requestedCurrency) {
        String normalized = (requestedCurrency == null || requestedCurrency.isBlank())
                ? DEFAULT_CURRENCY
                : requestedCurrency.trim().toUpperCase(Locale.ROOT);
        if (!SUPPORTED_CURRENCIES.contains(normalized)) {
            throw new BusinessException("Unsupported currency: " + normalized, HttpStatus.BAD_REQUEST);
        }
        return normalized;
    }

    private String generateUniqueAccountNumber() {
        for (int attempt = 0; attempt < 10; attempt++) {
            long digits = 100_000_000_000L + Math.abs(RANDOM.nextLong() % 900_000_000_000L);
            String candidate = "VL" + digits;
            if (!accountRepository.existsByAccountNumber(candidate)) {
                return candidate;
            }
        }
        throw new IllegalStateException("Unable to generate unique account number");
    }
}
