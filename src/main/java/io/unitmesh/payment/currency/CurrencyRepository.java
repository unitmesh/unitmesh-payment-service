package io.unitmesh.payment.currency;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface CurrencyRepository extends JpaRepository<Currency, String> {
    Optional<Currency> findByCodeIgnoreCase(String code);
    boolean existsByCodeIgnoreCase(String code);
    Optional<Currency> findByBaseCurrencyTrue();
    List<Currency> findByStatusOrderByCodeAsc(CurrencyStatus status);
    List<Currency> findByStatusAndCurrencyTypeOrderByCodeAsc(CurrencyStatus status, CurrencyType currencyType);
    List<Currency> findAllByOrderByCodeAsc();
}
