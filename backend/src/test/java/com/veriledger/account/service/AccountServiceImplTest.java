package com.veriledger.account.service;

import com.veriledger.account.dto.AccountResponse;
import com.veriledger.account.dto.CreateAccountRequest;
import com.veriledger.account.entity.Account;
import com.veriledger.account.entity.AccountStatus;
import com.veriledger.account.repository.AccountRepository;
import com.veriledger.audit.service.AuditService;
import com.veriledger.common.exception.BusinessException;
import com.veriledger.identity.entity.Role;
import com.veriledger.identity.entity.User;
import com.veriledger.identity.repository.UserRepository;
import com.veriledger.ledger.entity.LedgerAccount;
import com.veriledger.ledger.entity.LedgerAccountType;
import com.veriledger.ledger.repository.LedgerAccountRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;

import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AccountServiceImplTest {

    @Mock
    private AccountRepository accountRepository;
    @Mock
    private UserRepository userRepository;
    @Mock
    private LedgerAccountRepository ledgerAccountRepository;
    @Mock
    private AuditService auditService;

    private AccountServiceImpl accountService;

    @BeforeEach
    void setUp() {
        accountService = new AccountServiceImpl(
                accountRepository, userRepository, ledgerAccountRepository, auditService);
    }

    @Test
    void createAccountProvisionsCustomerLiabilityLedgerAccount() {
        UUID userId = UUID.randomUUID();
        User user = new User("Vikram", "vikram@example.com", "hash", Role.CUSTOMER);
        setId(user, userId);

        when(userRepository.findById(userId)).thenReturn(Optional.of(user));
        when(accountRepository.existsByAccountNumber(any())).thenReturn(false);
        when(accountRepository.save(any(Account.class))).thenAnswer(inv -> {
            Account account = inv.getArgument(0);
            setId(account, UUID.randomUUID());
            return account;
        });
        when(ledgerAccountRepository.save(any(LedgerAccount.class))).thenAnswer(inv -> {
            LedgerAccount la = inv.getArgument(0);
            setId(la, UUID.randomUUID());
            return la;
        });

        AccountResponse response = accountService.createAccount(userId, new CreateAccountRequest("inr"));

        ArgumentCaptor<LedgerAccount> ledgerCaptor = ArgumentCaptor.forClass(LedgerAccount.class);
        verify(ledgerAccountRepository).save(ledgerCaptor.capture());

        LedgerAccount savedLedger = ledgerCaptor.getValue();
        assertThat(savedLedger.getAccountType()).isEqualTo(LedgerAccountType.CUSTOMER_DEPOSIT_LIABILITY);
        assertThat(savedLedger.getCurrency()).isEqualTo("INR");
        assertThat(response.currency()).isEqualTo("INR");
        assertThat(response.status()).isEqualTo(AccountStatus.ACTIVE);
        assertThat(response.accountNumber()).startsWith("VL");
        assertThat(response.ledgerAccountId()).isNotNull();
    }

    @Test
    void getAccountByIdBlocksOtherCustomer() {
        UUID ownerId = UUID.randomUUID();
        UUID strangerId = UUID.randomUUID();
        UUID accountId = UUID.randomUUID();

        User owner = new User("Owner", "owner@example.com", "hash", Role.CUSTOMER);
        setId(owner, ownerId);
        Account account = new Account(owner, "VL123456789012", "INR", AccountStatus.ACTIVE);
        setId(account, accountId);

        when(accountRepository.findWithUserById(accountId)).thenReturn(Optional.of(account));

        assertThatThrownBy(() -> accountService.getAccountById(accountId, strangerId, Role.CUSTOMER))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getStatus()).isEqualTo(HttpStatus.FORBIDDEN));
    }

    private void setId(Object entity, UUID id) {
        try {
            var field = entity.getClass().getDeclaredField("id");
            field.setAccessible(true);
            field.set(entity, id);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }
}
