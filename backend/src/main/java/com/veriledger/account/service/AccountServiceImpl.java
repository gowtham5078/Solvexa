package com.veriledger.account.service;

import com.veriledger.account.dto.AccountResponse;
import com.veriledger.account.dto.CreateAccountRequest;
import com.veriledger.account.entity.Account;
import com.veriledger.account.entity.AccountStatus;
import com.veriledger.account.repository.AccountRepository;
import com.veriledger.common.exception.BusinessException;
import com.veriledger.common.exception.ResourceNotFoundException;
import com.veriledger.identity.entity.Role;
import com.veriledger.identity.entity.User;
import com.veriledger.identity.repository.UserRepository;
import com.veriledger.ledger.entity.LedgerAccount;
import com.veriledger.ledger.entity.LedgerAccountStatus;
import com.veriledger.ledger.entity.LedgerAccountType;
import com.veriledger.ledger.repository.LedgerAccountRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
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

    public AccountServiceImpl(
            AccountRepository accountRepository,
            UserRepository userRepository,
            LedgerAccountRepository ledgerAccountRepository) {
        this.accountRepository = accountRepository;
        this.userRepository = userRepository;
        this.ledgerAccountRepository = ledgerAccountRepository;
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

        log.info("Created account id={} number={} for user={} with ledgerAccount={}",
                account.getId(), accountNumber, userId, savedLedgerAccount.getId());

        return AccountResponse.from(account, savedLedgerAccount.getId());
    }

    @Override
    @Transactional(readOnly = true)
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
    public List<AccountResponse> getAllAccounts() {
        List<Account> accounts = accountRepository.findAllByOrderByCreatedAtDesc();
        return mapAccountsWithLedgerIds(accounts);
    }

    private List<AccountResponse> mapAccountsWithLedgerIds(List<Account> accounts) {
        if (accounts.isEmpty()) {
            return List.of();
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
                .toList();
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
