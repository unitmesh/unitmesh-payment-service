package io.unitmesh.payment.ledger;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface LedgerAccountRepository extends JpaRepository<LedgerAccount, String> {
    Optional<LedgerAccount> findByAccountId(String accountId);
    List<LedgerAccount> findByAccountIdIn(Collection<String> accountIds);
    Optional<LedgerAccount> findBySystemAccountTypeAndCurrencyId(SystemAccountType systemAccountType, String currencyId);
    List<LedgerAccount> findByAccountIdIsNotNull();
}
