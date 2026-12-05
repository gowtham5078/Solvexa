package com.veriledger.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.veriledger.account.repository.AccountRepository;
import com.veriledger.ledger.entity.LedgerAccount;
import com.veriledger.ledger.repository.LedgerAccountRepository;
import com.veriledger.ledger.repository.LedgerEntryRepository;
import com.veriledger.transaction.dto.WithdrawalRequest;
import com.veriledger.transaction.repository.TransactionRepository;
import com.veriledger.transaction.service.TransactionService;
import com.veriledger.identity.entity.Role;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class TransactionIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private AccountRepository accountRepository;

    @Autowired
    private LedgerAccountRepository ledgerAccountRepository;

    @Autowired
    private LedgerEntryRepository ledgerEntryRepository;

    @Autowired
    private TransactionRepository transactionRepository;

    @Autowired
    private TransactionService transactionService;

    @Test
    void depositWithdrawTransferIdempotencyAndInsufficientBalanceFlow() throws Exception {
        CustomerSession alice = registerAndCreateAccount("Alice", "alice.tx@veriledger.test");
        CustomerSession bob = registerAndCreateAccount("Bob", "bob.tx@veriledger.test");

        long txCountBefore = transactionRepository.count();
        long entryCountBefore = ledgerEntryRepository.count();

        // 1. Deposit ₹5,000.00 (500,000 paise) into Alice's account
        String depositKey = "dep-" + UUID.randomUUID();
        mockMvc.perform(post("/api/v1/transactions/deposit")
                        .header("Authorization", "Bearer " + alice.token())
                        .header("Idempotency-Key", depositKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "accountId", alice.accountId(),
                                "amountMinor", 500_000L,
                                "currency", "INR"
                        ))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.transactionType").value("DEPOSIT"))
                .andExpect(jsonPath("$.data.amountMinor").value(500_000L))
                .andExpect(jsonPath("$.data.idempotentReplay").value(false));

        // 2. Duplicate idempotency key replays exact deposit without extra postings
        mockMvc.perform(post("/api/v1/transactions/deposit")
                        .header("Authorization", "Bearer " + alice.token())
                        .header("Idempotency-Key", depositKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "accountId", alice.accountId(),
                                "amountMinor", 500_000L,
                                "currency", "INR"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.idempotentReplay").value(true));

        assertThat(transactionRepository.count()).isEqualTo(txCountBefore + 1);
        assertThat(ledgerEntryRepository.count()).isEqualTo(entryCountBefore + 2);

        // Reusing same idempotency key with different amount returns 409 Conflict
        mockMvc.perform(post("/api/v1/transactions/deposit")
                        .header("Authorization", "Bearer " + alice.token())
                        .header("Idempotency-Key", depositKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "accountId", alice.accountId(),
                                "amountMinor", 100_000L,
                                "currency", "INR"
                        ))))
                .andExpect(status().isConflict());

        // 3. Withdraw ₹2,000.00 (200,000 paise) -> remaining ₹3,000.00 (300,000 paise)
        mockMvc.perform(post("/api/v1/transactions/withdraw")
                        .header("Authorization", "Bearer " + alice.token())
                        .header("Idempotency-Key", "wd-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "accountId", alice.accountId(),
                                "amountMinor", 200_000L,
                                "currency", "INR"
                        ))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.transactionType").value("WITHDRAWAL"))
                .andExpect(jsonPath("$.data.amountMinor").value(200_000L));

        // 4. Insufficient balance withdrawal (₹4,000.00 > ₹3,000.00) fails with 422 and leaves no partial records
        long txBeforeFail = transactionRepository.count();
        long entryBeforeFail = ledgerEntryRepository.count();
        mockMvc.perform(post("/api/v1/transactions/withdraw")
                        .header("Authorization", "Bearer " + alice.token())
                        .header("Idempotency-Key", "wd-fail-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "accountId", alice.accountId(),
                                "amountMinor", 400_000L,
                                "currency", "INR"
                        ))))
                .andExpect(status().isUnprocessableEntity());

        assertThat(transactionRepository.count()).isEqualTo(txBeforeFail);
        assertThat(ledgerEntryRepository.count()).isEqualTo(entryBeforeFail);

        // 5. Transfer ₹1,000.00 (100,000 paise) from Alice to Bob using Bob's accountNumber
        mockMvc.perform(post("/api/v1/transactions/transfer")
                        .header("Authorization", "Bearer " + alice.token())
                        .header("Idempotency-Key", "tr-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "sourceAccountId", alice.accountId(),
                                "destinationAccountNumber", bob.accountNumber(),
                                "amountMinor", 100_000L,
                                "currency", "INR"
                        ))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.transactionType").value("TRANSFER"))
                .andExpect(jsonPath("$.data.sourceAccountNumber").value(alice.accountNumber()))
                .andExpect(jsonPath("$.data.destinationAccountNumber").value(bob.accountNumber()));

        LedgerAccount aliceLedger = ledgerAccountRepository.findByOwnerAccountId(alice.accountId()).orElseThrow();
        LedgerAccount bobLedger = ledgerAccountRepository.findByOwnerAccountId(bob.accountId()).orElseThrow();

        assertThat(ledgerEntryRepository.calculateLiabilityBalanceMinor(aliceLedger.getId())).isEqualTo(200_000L);
        assertThat(ledgerEntryRepository.calculateLiabilityBalanceMinor(bobLedger.getId())).isEqualTo(100_000L);

        // 6. Transaction history reflects all 3 transactions for Alice and 1 incoming transfer for Bob
        mockMvc.perform(get("/api/v1/transactions/me")
                        .header("Authorization", "Bearer " + alice.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(3));

        mockMvc.perform(get("/api/v1/transactions/me")
                        .header("Authorization", "Bearer " + bob.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1));
    }

    @Test
    void concurrentWithdrawalsNeverCreateNegativeBalance() throws Exception {
        CustomerSession customer = registerAndCreateAccount("Concurrent User", "concurrent.tx@veriledger.test");

        // Deposit ₹1,000.00 (100,000 paise)
        mockMvc.perform(post("/api/v1/transactions/deposit")
                        .header("Authorization", "Bearer " + customer.token())
                        .header("Idempotency-Key", "conc-dep-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "accountId", customer.accountId(),
                                "amountMinor", 100_000L,
                                "currency", "INR"
                        ))))
                .andExpect(status().isCreated());

        int threadCount = 5;
        long withdrawAmount = 40_000L; // ₹400 each -> max 2 can succeed
        ExecutorService pool = Executors.newFixedThreadPool(threadCount);
        CountDownLatch ready = new CountDownLatch(threadCount);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Boolean>> futures = new ArrayList<>();

        for (int i = 0; i < threadCount; i++) {
            final String key = "conc-wd-" + i + "-" + UUID.randomUUID();
            Callable<Boolean> task = () -> {
                ready.countDown();
                start.await(5, TimeUnit.SECONDS);
                try {
                    transactionService.withdraw(
                            customer.userId(),
                            Role.CUSTOMER,
                            key,
                            new WithdrawalRequest(customer.accountId(), withdrawAmount, "INR", key)
                    );
                    return true;
                } catch (Exception ex) {
                    return false;
                }
            };
            futures.add(pool.submit(task));
        }

        assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
        start.countDown();

        int successes = 0;
        for (Future<Boolean> f : futures) {
            if (Boolean.TRUE.equals(f.get(10, TimeUnit.SECONDS))) {
                successes++;
            }
        }
        pool.shutdown();

        LedgerAccount ledger = ledgerAccountRepository.findByOwnerAccountId(customer.accountId()).orElseThrow();
        long finalBalance = ledgerEntryRepository.calculateLiabilityBalanceMinor(ledger.getId());

        assertThat(successes).isEqualTo(2);
        assertThat(finalBalance).isEqualTo(20_000L);
        assertThat(finalBalance).isGreaterThanOrEqualTo(0L);
    }

    private CustomerSession registerAndCreateAccount(String name, String email) throws Exception {
        MvcResult reg = mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", name,
                                "email", email,
                                "password", "SecurePass123!"
                        ))))
                .andExpect(status().isCreated())
                .andReturn();

        JsonNode regJson = objectMapper.readTree(reg.getResponse().getContentAsString());
        String token = regJson.path("data").path("accessToken").asText();
        UUID userId = UUID.fromString(regJson.path("data").path("user").path("id").asText());

        MvcResult acc = mockMvc.perform(post("/api/v1/accounts")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"currency\":\"INR\"}"))
                .andExpect(status().isCreated())
                .andReturn();

        JsonNode accJson = objectMapper.readTree(acc.getResponse().getContentAsString());
        UUID accountId = UUID.fromString(accJson.path("data").path("id").asText());
        String accountNumber = accJson.path("data").path("accountNumber").asText();
        return new CustomerSession(userId, token, accountId, accountNumber);
    }

    private record CustomerSession(UUID userId, String token, UUID accountId, String accountNumber) {
    }
}
