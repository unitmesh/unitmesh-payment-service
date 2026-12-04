package io.unitmesh.payment.ledger;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.List;

public interface LedgerEntryRepository extends JpaRepository<LedgerEntry, String> {

    List<LedgerEntry> findByTransactionIdOrderByCreatedAtAsc(String transactionId);

    List<LedgerEntry> findByTransactionIdIn(Collection<String> transactionIds);

    /**
     * Recomputes true balance (SUM(CREDIT) - SUM(DEBIT)) for every user ledger account
     * from committed (POSTED / REVERSED) ledger entries.
     */
    @Query("""
            SELECT la.accountId, COALESCE(SUM(CASE WHEN e.entryType = 'CREDIT' THEN e.amount ELSE -e.amount END), 0)
            FROM LedgerEntry e
            JOIN LedgerTransaction t ON e.transactionId = t.id
            JOIN LedgerAccount la ON e.ledgerAccountId = la.id
            WHERE la.accountId IS NOT NULL
              AND t.status IN ('POSTED', 'REVERSED')
            GROUP BY la.accountId
            """)
    List<Object[]> computeAllUserAccountBalances();

    @Query("""
            SELECT COALESCE(SUM(CASE WHEN e.entryType = 'CREDIT' THEN e.amount ELSE -e.amount END), 0)
            FROM LedgerEntry e
            JOIN LedgerTransaction t ON e.transactionId = t.id
            JOIN LedgerAccount la ON e.ledgerAccountId = la.id
            WHERE la.accountId = :accountId
              AND t.status IN ('POSTED', 'REVERSED')
            """)
    BigDecimal computeUserAccountBalance(@Param("accountId") String accountId);

    /**
     * Finds any transaction + currency pair where total debits != total credits.
     * In a healthy ledger this MUST ALWAYS return an empty list.
     */
    @Query("""
            SELECT e.transactionId, e.currencyId,
                   SUM(CASE WHEN e.entryType = 'DEBIT' THEN e.amount ELSE 0 END),
                   SUM(CASE WHEN e.entryType = 'CREDIT' THEN e.amount ELSE 0 END)
            FROM LedgerEntry e
            JOIN LedgerTransaction t ON e.transactionId = t.id
            WHERE t.status IN ('POSTED', 'REVERSED')
            GROUP BY e.transactionId, e.currencyId
            HAVING SUM(CASE WHEN e.entryType = 'DEBIT' THEN e.amount ELSE 0 END)
                <> SUM(CASE WHEN e.entryType = 'CREDIT' THEN e.amount ELSE 0 END)
            """)
    List<Object[]> findUnbalancedTransactions();
}
