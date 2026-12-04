package io.unitmesh.payment.ledger;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface LedgerTransactionRepository extends JpaRepository<LedgerTransaction, String>, JpaSpecificationExecutor<LedgerTransaction> {

    Optional<LedgerTransaction> findByReference(String reference);

    boolean existsByOriginalTransactionIdAndTransactionTypeAndStatus(
            String originalTransactionId, TransactionType transactionType, TransactionStatus status);

    Page<LedgerTransaction> findAllByOrderByCreatedAtDesc(Pageable pageable);

    @Query("""
            SELECT COALESCE(SUM(e.amount), 0)
            FROM LedgerEntry e
            JOIN LedgerTransaction t ON e.transactionId = t.id
            JOIN LedgerAccount la ON e.ledgerAccountId = la.id
            WHERE t.transactionType = 'MINT'
              AND t.status IN ('POSTED', 'REVERSED')
              AND la.accountId IS NOT NULL
              AND e.entryType = 'CREDIT'
              AND t.initiatorUserId = :userId
              AND t.currencyId = :currencyId
              AND t.createdAt >= :since
            """)
    BigDecimal sumUserCurrencyMintedSince(
            @Param("userId") String userId,
            @Param("currencyId") String currencyId,
            @Param("since") Instant since);

    @Query("""
            SELECT COALESCE(SUM(e.amount), 0)
            FROM LedgerEntry e
            JOIN LedgerTransaction t ON e.transactionId = t.id
            JOIN LedgerAccount la ON e.ledgerAccountId = la.id
            WHERE t.transactionType = 'MINT'
              AND t.status IN ('POSTED', 'REVERSED')
              AND la.accountId IS NOT NULL
              AND e.entryType = 'CREDIT'
              AND t.initiatorUserId = :userId
              AND t.createdAt >= :since
            """)
    BigDecimal sumUserMintedSince(
            @Param("userId") String userId,
            @Param("since") Instant since);

    @Query("""
            SELECT COALESCE(SUM(e.amount), 0)
            FROM LedgerEntry e
            JOIN LedgerTransaction t ON e.transactionId = t.id
            JOIN LedgerAccount la ON e.ledgerAccountId = la.id
            WHERE t.transactionType = 'MINT'
              AND t.status IN ('POSTED', 'REVERSED')
              AND la.accountId IS NOT NULL
              AND e.entryType = 'CREDIT'
              AND t.currencyId = :currencyId
              AND t.createdAt >= :since
            """)
    BigDecimal sumCurrencyMintedSince(
            @Param("currencyId") String currencyId,
            @Param("since") Instant since);

    /**
     * Net issued supply for a currency = SUM(DEBIT ISSUANCE) - SUM(CREDIT ISSUANCE)
     * across all committed (POSTED / REVERSED) transactions.
     */
    @Query("""
            SELECT COALESCE(SUM(CASE WHEN e.entryType = 'DEBIT' THEN e.amount ELSE -e.amount END), 0)
            FROM LedgerEntry e
            JOIN LedgerTransaction t ON e.transactionId = t.id
            JOIN LedgerAccount la ON e.ledgerAccountId = la.id
            WHERE la.systemAccountType = 'ISSUANCE'
              AND la.currencyId = :currencyId
              AND t.status IN ('POSTED', 'REVERSED')
            """)
    BigDecimal computeNetIssuedSupply(@Param("currencyId") String currencyId);

    @Query("""
            SELECT DISTINCT t.id
            FROM LedgerTransaction t
            JOIN LedgerEntry e ON e.transactionId = t.id
            WHERE e.ledgerAccountId IN :ledgerAccountIds
              AND (:from IS NULL OR t.createdAt >= :from)
              AND (:to IS NULL OR t.createdAt <= :to)
              AND (:currencyId IS NULL OR t.currencyId = :currencyId OR t.sourceCurrencyId = :currencyId OR t.targetCurrencyId = :currencyId)
              AND (:type IS NULL OR t.transactionType = :type)
              AND (:status IS NULL OR t.status = :status)
              AND (:entryType IS NULL OR e.entryType = :entryType)
            """)
    List<String> findMatchingTransactionIds(
            @Param("ledgerAccountIds") Collection<String> ledgerAccountIds,
            @Param("from") Instant from,
            @Param("to") Instant to,
            @Param("currencyId") String currencyId,
            @Param("type") TransactionType type,
            @Param("status") TransactionStatus status,
            @Param("entryType") EntryType entryType);

    Page<LedgerTransaction> findByIdIn(Collection<String> ids, Pageable pageable);

    @Query("""
            SELECT t.currencyId, COUNT(t), COALESCE(SUM(e.amount), 0)
            FROM LedgerTransaction t
            JOIN LedgerEntry e ON e.transactionId = t.id
            WHERE t.status IN ('POSTED', 'REVERSED')
              AND e.entryType = 'DEBIT'
              AND e.currencyId = t.currencyId
            GROUP BY t.currencyId
            """)
    List<Object[]> summarizeVolumeByCurrency();
}
