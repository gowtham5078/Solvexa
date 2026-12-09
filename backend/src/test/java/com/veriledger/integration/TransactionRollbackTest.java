package com.veriledger.integration;

import com.veriledger.account.dto.AccountResponse;
import com.veriledger.account.dto.CreateAccountRequest;
import com.veriledger.account.service.AccountService;
import com.veriledger.audit.repository.AuditEventRepository;
import com.veriledger.events.outbox.OutboxEventRepository;
import com.veriledger.identity.dto.AuthResponse;
import com.veriledger.identity.dto.RegisterRequest;
import com.veriledger.identity.entity.Role;
import com.veriledger.identity.service.AuthService;
import com.veriledger.ledger.repository.LedgerEntryRepository;
import com.veriledger.transaction.dto.DepositRequest;
import com.veriledger.transaction.repository.TransactionRepository;
import com.veriledger.transaction.service.TransactionService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyIterable;
import static org.mockito.Mockito.doThrow;

@SpringBootTest
@ActiveProfiles("test")
class TransactionRollbackTest {

    @Autowired
    private AuthService authService;

    @Autowired
    private AccountService accountService;

    @Autowired
    private TransactionService transactionService;

    @Autowired
    private TransactionRepository transactionRepository;

    @Autowired
    private AuditEventRepository auditEventRepository;

    @Autowired
    private OutboxEventRepository outboxEventRepository;

    @MockitoSpyBean
    private LedgerEntryRepository ledgerEntryRepository;

    @Test
    void failedLedgerPostingRollsBackFinancialTransactionCompletely() {
        AuthResponse auth = authService.register(new RegisterRequest(
                "Rollback User", "rollback@veriledger.test", "StrongPass123!"
        ));
        AccountResponse account = accountService.createAccount(auth.user().id(), new CreateAccountRequest("INR"));

        long txCountBefore = transactionRepository.count();
        long entryCountBefore = ledgerEntryRepository.count();
        long auditCountBefore = auditEventRepository.count();
        long outboxCountBefore = outboxEventRepository.count();

        doThrow(new RuntimeException("Simulated ledger persistence failure"))
                .when(ledgerEntryRepository).saveAll(anyIterable());

        String key = "rb-" + UUID.randomUUID();
        assertThatThrownBy(() -> transactionService.deposit(
                auth.user().id(),
                Role.CUSTOMER,
                key,
                new DepositRequest(account.id(), 50_000L, "INR", key)
        )).isInstanceOf(RuntimeException.class);

        assertThat(transactionRepository.count()).isEqualTo(txCountBefore);
        assertThat(ledgerEntryRepository.count()).isEqualTo(entryCountBefore);
        assertThat(auditEventRepository.count()).isEqualTo(auditCountBefore);
        assertThat(outboxEventRepository.count()).isEqualTo(outboxCountBefore);
        assertThat(transactionRepository.findByIdempotencyKey(key)).isEmpty();
    }
}
