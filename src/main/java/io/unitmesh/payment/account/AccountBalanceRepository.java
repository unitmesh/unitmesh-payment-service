package io.unitmesh.payment.account;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface AccountBalanceRepository extends JpaRepository<AccountBalance, String> {

    /**
     * Deterministic ascending account_id pessimistic lock (SELECT ... FOR UPDATE) to prevent deadlocks and overspend.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT ab FROM AccountBalance ab WHERE ab.accountId IN :accountIds ORDER BY ab.accountId ASC")
    List<AccountBalance> lockByAccountIdInOrderByAccountIdAsc(@Param("accountIds") Collection<String> accountIds);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT ab FROM AccountBalance ab WHERE ab.accountId = :accountId")
    Optional<AccountBalance> lockByAccountId(@Param("accountId") String accountId);

    List<AccountBalance> findByAccountIdIn(Collection<String> accountIds);
}
