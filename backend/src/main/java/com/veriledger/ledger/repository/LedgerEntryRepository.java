package com.veriledger.ledger.repository;

import com.veriledger.ledger.entity.EntrySide;
import com.veriledger.ledger.entity.LedgerAccountType;
import com.veriledger.ledger.entity.LedgerEntry;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface LedgerEntryRepository extends JpaRepository<LedgerEntry, UUID>, JpaSpecificationExecutor<LedgerEntry> {

    @Override
    @EntityGraph(attributePaths = {"transaction", "ledgerAccount", "ledgerAccount.ownerAccount"})
    Page<LedgerEntry> findAll(Specification<LedgerEntry> spec, Pageable pageable);

    @EntityGraph(attributePaths = {"ledgerAccount", "ledgerAccount.ownerAccount", "ledgerAccount.ownerAccount.user"})
    List<LedgerEntry> findAllByTransactionIdOrderByCreatedAtAsc(UUID transactionId);

    @EntityGraph(attributePaths = {"transaction", "ledgerAccount", "ledgerAccount.ownerAccount"})
    List<LedgerEntry> findAllByTransactionIdInOrderByCreatedAtAsc(Collection<UUID> transactionIds);

    @Query("""
            SELECT COALESCE(SUM(e.amountMinor), 0)
            FROM LedgerEntry e
            WHERE e.ledgerAccount.id = :ledgerAccountId
              AND e.entrySide = :entrySide
            """)
    long sumByLedgerAccountIdAndEntrySide(
            @Param("ledgerAccountId") UUID ledgerAccountId,
            @Param("entrySide") EntrySide entrySide
    );

    @Query("""
            SELECT COALESCE(SUM(
                CASE WHEN e.entrySide = com.veriledger.ledger.entity.EntrySide.CREDIT
                     THEN e.amountMinor
                     ELSE -e.amountMinor
                END
            ), 0)
            FROM LedgerEntry e
            WHERE e.ledgerAccount.id = :ledgerAccountId
            """)
    long calculateLiabilityBalanceMinor(@Param("ledgerAccountId") UUID ledgerAccountId);

    @Query("""
            SELECT COALESCE(SUM(
                CASE WHEN e.entrySide = com.veriledger.ledger.entity.EntrySide.DEBIT
                     THEN e.amountMinor
                     ELSE -e.amountMinor
                END
            ), 0)
            FROM LedgerEntry e
            WHERE e.ledgerAccount.id = :ledgerAccountId
            """)
    long calculateAssetBalanceMinor(@Param("ledgerAccountId") UUID ledgerAccountId);

    @Query("""
            SELECT COALESCE(SUM(e.amountMinor), 0)
            FROM LedgerEntry e
            WHERE e.ledgerAccount.currency = :currency
              AND e.entrySide = :entrySide
            """)
    long sumAllByCurrencyAndEntrySide(
            @Param("currency") String currency,
            @Param("entrySide") EntrySide entrySide
    );

    @Query("""
            SELECT COALESCE(SUM(
                CASE WHEN e.entrySide = com.veriledger.ledger.entity.EntrySide.CREDIT
                     THEN e.amountMinor
                     ELSE -e.amountMinor
                END
            ), 0)
            FROM LedgerEntry e
            WHERE e.ledgerAccount.accountType = :accountType
              AND e.ledgerAccount.currency = :currency
            """)
    long sumLiabilityBalanceByTypeAndCurrency(
            @Param("accountType") LedgerAccountType accountType,
            @Param("currency") String currency
    );

    @Query("""
            SELECT COALESCE(SUM(
                CASE WHEN e.entrySide = com.veriledger.ledger.entity.EntrySide.DEBIT
                     THEN e.amountMinor
                     ELSE -e.amountMinor
                END
            ), 0)
            FROM LedgerEntry e
            WHERE e.ledgerAccount.accountType = :accountType
              AND e.ledgerAccount.currency = :currency
            """)
    long sumAssetBalanceByTypeAndCurrency(
            @Param("accountType") LedgerAccountType accountType,
            @Param("currency") String currency
    );

    @Query("""
            SELECT DISTINCT e.transaction.id
            FROM LedgerEntry e
            WHERE e.ledgerAccount.ownerAccount.user.id = :userId
            """)
    List<UUID> findDistinctTransactionIdsByUserId(@Param("userId") UUID userId);

    @Query("""
            SELECT DISTINCT e.transaction.id
            FROM LedgerEntry e
            WHERE e.ledgerAccount.ownerAccount.id = :accountId
            """)
    List<UUID> findDistinctTransactionIdsByAccountId(@Param("accountId") UUID accountId);

    @Query(value = "SELECT NEXTVAL('ledger_entry_seq')", nativeQuery = true)
    long nextLedgerSequence();

    @Query("SELECT COALESCE(MAX(e.ledgerSequence), 0) FROM LedgerEntry e WHERE e.transaction.status = com.veriledger.transaction.entity.TransactionStatus.COMPLETED")
    long findMaxCompletedLedgerSequence();

    @Query("""
            SELECT COALESCE(SUM(e.amountMinor), 0)
            FROM LedgerEntry e
            WHERE e.ledgerAccount.id = :ledgerAccountId
              AND e.entrySide = :entrySide
              AND e.ledgerSequence <= :watermark
              AND e.transaction.status = com.veriledger.transaction.entity.TransactionStatus.COMPLETED
            """)
    long sumByLedgerAccountIdAndEntrySideUpToWatermark(
            @Param("ledgerAccountId") UUID ledgerAccountId,
            @Param("entrySide") EntrySide entrySide,
            @Param("watermark") long watermark
    );

    @Query("""
            SELECT COALESCE(SUM(e.amountMinor), 0)
            FROM LedgerEntry e
            WHERE e.ledgerAccount.currency = :currency
              AND e.entrySide = :entrySide
              AND e.ledgerSequence <= :watermark
              AND e.transaction.status = com.veriledger.transaction.entity.TransactionStatus.COMPLETED
            """)
    long sumAllByCurrencyAndEntrySideUpToWatermark(
            @Param("currency") String currency,
            @Param("entrySide") EntrySide entrySide,
            @Param("watermark") long watermark
    );

    @Query("""
            SELECT COALESCE(SUM(
                CASE WHEN e.entrySide = com.veriledger.ledger.entity.EntrySide.CREDIT
                     THEN e.amountMinor
                     ELSE -e.amountMinor
                END
            ), 0)
            FROM LedgerEntry e
            WHERE e.ledgerAccount.accountType = :accountType
              AND e.ledgerAccount.currency = :currency
              AND e.ledgerSequence <= :watermark
              AND e.transaction.status = com.veriledger.transaction.entity.TransactionStatus.COMPLETED
            """)
    long sumLiabilityBalanceByTypeAndCurrencyUpToWatermark(
            @Param("accountType") LedgerAccountType accountType,
            @Param("currency") String currency,
            @Param("watermark") long watermark
    );

    @Query("""
            SELECT COALESCE(SUM(
                CASE WHEN e.entrySide = com.veriledger.ledger.entity.EntrySide.DEBIT
                     THEN e.amountMinor
                     ELSE -e.amountMinor
                END
            ), 0)
            FROM LedgerEntry e
            WHERE e.ledgerAccount.accountType = :accountType
              AND e.ledgerAccount.currency = :currency
              AND e.ledgerSequence <= :watermark
              AND e.transaction.status = com.veriledger.transaction.entity.TransactionStatus.COMPLETED
            """)
    long sumAssetBalanceByTypeAndCurrencyUpToWatermark(
            @Param("accountType") LedgerAccountType accountType,
            @Param("currency") String currency,
            @Param("watermark") long watermark
    );

    @Query("""
            SELECT COUNT(e)
            FROM LedgerEntry e
            WHERE e.ledgerAccount.currency = :currency
              AND e.ledgerSequence <= :watermark
              AND e.transaction.status <> com.veriledger.transaction.entity.TransactionStatus.COMPLETED
            """)
    long countNonCompletedEntriesUpToWatermark(
            @Param("currency") String currency,
            @Param("watermark") long watermark
    );

    @EntityGraph(attributePaths = {"transaction", "ledgerAccount", "ledgerAccount.ownerAccount"})
    @Query("""
            SELECT e FROM LedgerEntry e
            WHERE e.ledgerAccount.id = :ledgerAccountId
              AND e.createdAt >= :fromTime
              AND e.createdAt <= :toTime
            ORDER BY e.createdAt ASC, e.ledgerSequence ASC
            """)
    List<LedgerEntry> findStatementEntries(
            @Param("ledgerAccountId") UUID ledgerAccountId,
            @Param("fromTime") java.time.Instant fromTime,
            @Param("toTime") java.time.Instant toTime
    );

    @Query("""
            SELECT COALESCE(SUM(
                CASE WHEN e.entrySide = com.veriledger.ledger.entity.EntrySide.CREDIT
                     THEN e.amountMinor
                     ELSE -e.amountMinor
                END
            ), 0)
            FROM LedgerEntry e
            WHERE e.ledgerAccount.id = :ledgerAccountId
              AND e.createdAt < :beforeTime
            """)
    long calculateLiabilityBalanceBefore(
            @Param("ledgerAccountId") UUID ledgerAccountId,
            @Param("beforeTime") java.time.Instant beforeTime
    );
}
