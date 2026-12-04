package io.unitmesh.payment.account;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface AccountRepository extends JpaRepository<Account, String> {
    Optional<Account> findByAccountNumber(String accountNumber);
    boolean existsByAccountNumber(String accountNumber);
    List<Account> findByOwnerUserIdOrderByCreatedAtDesc(String ownerUserId);
    List<Account> findByOwnerUserIdAndCurrencyIdAndStatus(String ownerUserId, String currencyId, AccountStatus status);
    List<Account> findByProjectIdOrderByCreatedAtDesc(String projectId);
    List<Account> findByIdIn(Collection<String> ids);
    Page<Account> findAllByOrderByCreatedAtDesc(Pageable pageable);
    long countByStatus(AccountStatus status);
}
