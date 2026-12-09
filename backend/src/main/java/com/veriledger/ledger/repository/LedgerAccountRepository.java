package com.veriledger.ledger.repository;

import com.veriledger.ledger.entity.LedgerAccount;
import com.veriledger.ledger.entity.LedgerAccountType;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface LedgerAccountRepository extends JpaRepository<LedgerAccount, UUID> {

    Optional<LedgerAccount> findByOwnerAccountId(UUID ownerAccountId);

    List<LedgerAccount> findAllByOwnerAccountIdIn(Collection<UUID> ownerAccountIds);

    List<LedgerAccount> findAllByAccountTypeAndCurrencyOrderByCreatedAtAsc(
            LedgerAccountType accountType,
            String currency
    );

    Optional<LedgerAccount> findByAccountTypeAndCurrencyAndOwnerAccountIsNull(
            LedgerAccountType accountType,
            String currency
    );

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT la FROM LedgerAccount la WHERE la.accountType = :accountType AND la.currency = :currency AND la.ownerAccount IS NULL")
    Optional<LedgerAccount> findByAccountTypeAndCurrencyAndOwnerAccountIsNullForUpdate(
            @Param("accountType") LedgerAccountType accountType,
            @Param("currency") String currency
    );

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT la FROM LedgerAccount la WHERE la.id IN :ids ORDER BY la.id ASC")
    List<LedgerAccount> findAllByIdInOrderByIdAscForUpdate(@Param("ids") Collection<UUID> ids);
}
