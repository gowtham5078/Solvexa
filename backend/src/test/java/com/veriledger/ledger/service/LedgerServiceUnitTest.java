package com.veriledger.ledger.service;

import com.veriledger.account.repository.AccountRepository;
import com.veriledger.audit.service.AuditService;
import com.veriledger.common.exception.BusinessException;
import com.veriledger.events.outbox.OutboxService;
import com.veriledger.identity.entity.Role;
import com.veriledger.identity.entity.User;
import com.veriledger.identity.repository.UserRepository;
import com.veriledger.ledger.dto.JournalLine;
import com.veriledger.ledger.entity.EntrySide;
import com.veriledger.ledger.entity.LedgerAccount;
import com.veriledger.ledger.entity.LedgerAccountStatus;
import com.veriledger.ledger.entity.LedgerAccountType;
import com.veriledger.ledger.repository.LedgerAccountRepository;
import com.veriledger.ledger.repository.LedgerEntryRepository;
import com.veriledger.transaction.entity.FinancialTransaction;
import com.veriledger.transaction.entity.TransactionStatus;
import com.veriledger.transaction.entity.TransactionType;
import com.veriledger.transaction.repository.TransactionRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class LedgerServiceUnitTest {

    @Mock
    private LedgerEntryRepository ledgerEntryRepository;
    @Mock
    private LedgerAccountRepository ledgerAccountRepository;
    @Mock
    private AccountRepository accountRepository;
    @Mock
    private TransactionRepository transactionRepository;
    @Mock
    private UserRepository userRepository;
    @Mock
    private AuditService auditService;
    @Mock
    private OutboxService outboxService;

    private LedgerServiceImpl ledgerService;

    @BeforeEach
    void setUp() {
        ledgerService = new LedgerServiceImpl(
                ledgerEntryRepository,
                ledgerAccountRepository,
                accountRepository,
                transactionRepository,
                userRepository,
                auditService,
                outboxService
        );
    }

    @Test
    void postJournalRejectsUnbalancedDebitAndCreditTotals() {
        FinancialTransaction tx = createPersistedTx("INR", 500_000L);
        LedgerAccount bank = new LedgerAccount("BANK_CASH", LedgerAccountType.BANK_CASH_ASSET, null, "INR", LedgerAccountStatus.ACTIVE);
        LedgerAccount customer = new LedgerAccount("CUST_1", LedgerAccountType.CUSTOMER_DEPOSIT_LIABILITY, null, "INR", LedgerAccountStatus.ACTIVE);

        assertThatThrownBy(() -> ledgerService.postJournal(tx, List.of(
                new JournalLine(bank, EntrySide.DEBIT, 500_000L),
                new JournalLine(customer, EntrySide.CREDIT, 400_000L)
        )))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("Unbalanced journal")
                .satisfies(ex -> assertThat(((BusinessException) ex).getStatus()).isEqualTo(HttpStatus.BAD_REQUEST));

        verify(ledgerEntryRepository, never()).saveAll(anyList());
    }

    @Test
    void postJournalRejectsCurrencyMismatch() {
        FinancialTransaction tx = createPersistedTx("INR", 500_000L);
        LedgerAccount bank = new LedgerAccount("BANK_CASH_USD", LedgerAccountType.BANK_CASH_ASSET, null, "USD", LedgerAccountStatus.ACTIVE);
        LedgerAccount customer = new LedgerAccount("CUST_1", LedgerAccountType.CUSTOMER_DEPOSIT_LIABILITY, null, "INR", LedgerAccountStatus.ACTIVE);

        assertThatThrownBy(() -> ledgerService.postJournal(tx, List.of(
                new JournalLine(bank, EntrySide.DEBIT, 500_000L),
                new JournalLine(customer, EntrySide.CREDIT, 500_000L)
        )))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("Currency mismatch");

        verify(ledgerEntryRepository, never()).saveAll(anyList());
    }

    @Test
    void postJournalSavesBalancedEntriesAtomically() {
        FinancialTransaction tx = createPersistedTx("INR", 500_000L);
        LedgerAccount bank = new LedgerAccount("BANK_CASH", LedgerAccountType.BANK_CASH_ASSET, null, "INR", LedgerAccountStatus.ACTIVE);
        LedgerAccount customer = new LedgerAccount("CUST_1", LedgerAccountType.CUSTOMER_DEPOSIT_LIABILITY, null, "INR", LedgerAccountStatus.ACTIVE);

        when(ledgerEntryRepository.nextLedgerSequence()).thenReturn(1L, 2L);
        when(ledgerEntryRepository.saveAll(anyList())).thenAnswer(inv -> inv.getArgument(0));

        var saved = ledgerService.postJournal(tx, List.of(
                new JournalLine(bank, EntrySide.DEBIT, 500_000L),
                new JournalLine(customer, EntrySide.CREDIT, 500_000L)
        ));

        assertThat(saved).hasSize(2);
        assertThat(saved).allSatisfy(entry -> {
            assertThat(entry.getCurrency()).isEqualTo("INR");
            assertThat(entry.getLedgerSequence()).isPositive();
            assertThat(entry.getPostedAt()).isNotNull();
            assertThat(entry.getTransaction()).isSameAs(tx);
        });
        verify(ledgerEntryRepository).saveAll(anyList());
    }

    @Test
    void applicationServiceRejectsEntryUpdateAndDeletion() {
        UUID entryId = UUID.randomUUID();
        assertThatThrownBy(() -> ledgerService.rejectEntryUpdate(entryId))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getStatus()).isEqualTo(HttpStatus.CONFLICT));

        assertThatThrownBy(() -> ledgerService.rejectEntryDeletion(entryId))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getStatus()).isEqualTo(HttpStatus.CONFLICT));
    }

    private FinancialTransaction createPersistedTx(String currency, long amountMinor) {
        User user = new User("Tester", "tester@veriledger.test", "hash", Role.CUSTOMER);
        FinancialTransaction tx = new FinancialTransaction(
                user, "key-" + UUID.randomUUID(), TransactionType.DEPOSIT, amountMinor, currency, TransactionStatus.COMPLETED
        );
        try {
            var idField = FinancialTransaction.class.getDeclaredField("id");
            idField.setAccessible(true);
            idField.set(tx, UUID.randomUUID());
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
        return tx;
    }
}
