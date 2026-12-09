package com.veriledger.common.controller;

import com.veriledger.account.entity.Account;
import com.veriledger.account.entity.AccountStatus;
import com.veriledger.account.repository.AccountRepository;
import com.veriledger.attestation.entity.AttestationStatus;
import com.veriledger.attestation.entity.BankAttestation;
import com.veriledger.attestation.repository.BankAttestationRepository;
import com.veriledger.common.dto.AdminAnalyticsResponse;
import com.veriledger.common.response.ApiResponse;
import com.veriledger.identity.entity.Role;
import com.veriledger.identity.repository.UserRepository;
import com.veriledger.ledger.dto.ReconciliationReportResponse;
import com.veriledger.ledger.service.LedgerService;
import com.veriledger.proof.dto.ProofRecordResponse;
import com.veriledger.proof.repository.ProofRecordRepository;
import com.veriledger.snapshot.dto.SnapshotResponse;
import com.veriledger.snapshot.entity.FinancialSnapshot;
import com.veriledger.snapshot.entity.SnapshotReviewStatus;
import com.veriledger.snapshot.repository.FinancialSnapshotRepository;
import com.veriledger.transaction.entity.FinancialTransaction;
import com.veriledger.transaction.entity.TransactionStatus;
import com.veriledger.transaction.entity.TransactionType;
import com.veriledger.transaction.repository.TransactionRepository;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/admin/analytics")
@PreAuthorize("hasRole('ADMIN')")
public class AdminAnalyticsController {

    private final LedgerService ledgerService;
    private final AccountRepository accountRepository;
    private final UserRepository userRepository;
    private final TransactionRepository transactionRepository;
    private final FinancialSnapshotRepository snapshotRepository;
    private final BankAttestationRepository attestationRepository;
    private final ProofRecordRepository proofRecordRepository;

    public AdminAnalyticsController(
            LedgerService ledgerService,
            AccountRepository accountRepository,
            UserRepository userRepository,
            TransactionRepository transactionRepository,
            FinancialSnapshotRepository snapshotRepository,
            BankAttestationRepository attestationRepository,
            ProofRecordRepository proofRecordRepository) {
        this.ledgerService = ledgerService;
        this.accountRepository = accountRepository;
        this.userRepository = userRepository;
        this.transactionRepository = transactionRepository;
        this.snapshotRepository = snapshotRepository;
        this.attestationRepository = attestationRepository;
        this.proofRecordRepository = proofRecordRepository;
    }

    @GetMapping
    @Transactional(readOnly = true)
    public ResponseEntity<ApiResponse<AdminAnalyticsResponse>> getAnalytics(
            @RequestParam(defaultValue = "INR") String currency,
            @RequestParam(defaultValue = "14") int days) {
        String normCurrency = (currency == null || currency.isBlank())
                ? "INR"
                : currency.trim().toUpperCase(Locale.ROOT);
        int safeDays = Math.min(90, Math.max(1, days));

        ReconciliationReportResponse recon = ledgerService.reconcile(normCurrency);
        List<Account> allAccounts = accountRepository.findAllByOrderByCreatedAtDesc();
        int activeAccounts = (int) allAccounts.stream().filter(a -> a.getStatus() == AccountStatus.ACTIVE).count();
        int frozenAccounts = (int) allAccounts.stream().filter(a -> a.getStatus() == AccountStatus.FROZEN).count();
        int closedAccounts = (int) allAccounts.stream().filter(a -> a.getStatus() == AccountStatus.CLOSED).count();

        List<FinancialSnapshot> snapshots = snapshotRepository.findAllByCurrencyOrderByCreatedAtDesc(normCurrency);
        int pendingReviews = (int) snapshots.stream()
                .filter(s -> s.getReviewStatus() == SnapshotReviewStatus.UNDER_EXTERNAL_REVIEW
                        || s.getReviewStatus() == SnapshotReviewStatus.RECONCILED)
                .count();

        SnapshotResponse latestSnapshot = snapshots.isEmpty()
                ? null
                : SnapshotResponse.from(snapshots.getFirst(), null, List.of());

        ProofRecordResponse latestProof = proofRecordRepository.findAll().stream()
                .max(Comparator.comparing(com.veriledger.proof.entity.ProofRecord::getGeneratedAt))
                .map(ProofRecordResponse::from)
                .orElse(null);

        Long latestAttestedAssets = null;
        if (!snapshots.isEmpty()) {
            latestAttestedAssets = attestationRepository
                    .findFirstBySnapshotIdAndStatusOrderByVerifiedAtDesc(snapshots.getFirst().getId(), AttestationStatus.ACCEPTED)
                    .map(BankAttestation::getAssetAmountMinor)
                    .orElse(null);
        }

        long assetNumerator = latestAttestedAssets != null ? latestAttestedAssets : recon.totalBankCashAssetsMinor();
        Double coveragePercent = recon.totalCustomerLiabilitiesMinor() > 0
                ? Math.round((assetNumerator * 10000.0) / recon.totalCustomerLiabilitiesMinor()) / 100.0
                : (assetNumerator > 0 ? 100.0 : null);

        List<FinancialTransaction> txs = transactionRepository.findAllByOrderByCreatedAtDesc();
        long failedTxCount = txs.stream().filter(t -> t.getStatus() == TransactionStatus.FAILED).count();

        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        Map<String, long[]> dayMap = new LinkedHashMap<>();
        for (int i = safeDays - 1; i >= 0; i--) {
            dayMap.put(today.minusDays(i).toString(), new long[4]); // 0:dep,1:wdr,2:trf,3:cnt
        }
        Instant cutoff = today.minusDays(safeDays - 1L).atStartOfDay().toInstant(ZoneOffset.UTC);
        for (FinancialTransaction tx : txs) {
            if (tx.getCreatedAt().isBefore(cutoff) || tx.getStatus() != TransactionStatus.COMPLETED) {
                continue;
            }
            String day = LocalDate.ofInstant(tx.getCreatedAt(), ZoneOffset.UTC).toString();
            long[] arr = dayMap.get(day);
            if (arr == null) {
                continue;
            }
            arr[3] += 1;
            if (tx.getTransactionType() == TransactionType.DEPOSIT) {
                arr[0] += tx.getAmountMinor();
            } else if (tx.getTransactionType() == TransactionType.WITHDRAWAL) {
                arr[1] += tx.getAmountMinor();
            } else if (tx.getTransactionType() == TransactionType.TRANSFER) {
                arr[2] += tx.getAmountMinor();
            }
        }
        List<AdminAnalyticsResponse.DailyTransactionPoint> dailyFlows = new ArrayList<>();
        dayMap.forEach((d, arr) -> dailyFlows.add(
                new AdminAnalyticsResponse.DailyTransactionPoint(d, arr[0], arr[1], arr[2], arr[3])
        ));

        List<AdminAnalyticsResponse.SnapshotCoveragePoint> snapshotHistory = snapshots.stream()
                .limit(10)
                .map(s -> {
                    long assets = attestationRepository
                            .findFirstBySnapshotIdAndStatusOrderByVerifiedAtDesc(s.getId(), AttestationStatus.ACCEPTED)
                            .map(BankAttestation::getAssetAmountMinor)
                            .orElse(s.getTotalBankAssetsMinor());
                    double cov = s.getTotalLiabilitiesMinor() > 0
                            ? Math.round((assets * 10000.0) / s.getTotalLiabilitiesMinor()) / 100.0
                            : 100.0;
                    return new AdminAnalyticsResponse.SnapshotCoveragePoint(
                            s.getId().toString(),
                            s.getCreatedAt().truncatedTo(ChronoUnit.SECONDS).toString(),
                            s.getTotalLiabilitiesMinor(),
                            assets,
                            cov,
                            s.getReviewStatus().name()
                    );
                })
                .toList();

        return ResponseEntity.ok(ApiResponse.ok(new AdminAnalyticsResponse(
                normCurrency,
                recon.totalCustomerLiabilitiesMinor(),
                recon.totalBankCashAssetsMinor(),
                latestAttestedAssets,
                coveragePercent,
                userRepository.countByRole(Role.CUSTOMER),
                allAccounts.size(),
                activeAccounts,
                frozenAccounts,
                closedAccounts,
                pendingReviews,
                snapshots.size(),
                txs.size(),
                failedTxCount,
                latestSnapshot,
                latestProof,
                dailyFlows,
                snapshotHistory
        )));
    }
}
