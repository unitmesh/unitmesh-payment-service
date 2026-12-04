package io.unitmesh.payment.currency;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface CurrencyRateVersionRepository extends JpaRepository<CurrencyRateVersion, String> {

    List<CurrencyRateVersion> findByCurrencyIdOrderByVersionNumberDesc(String currencyId);

    Optional<CurrencyRateVersion> findFirstByCurrencyIdOrderByVersionNumberDesc(String currencyId);

    @Query("""
            SELECT v FROM CurrencyRateVersion v
            WHERE v.currencyId = :currencyId
              AND v.effectiveFrom <= :at
              AND (v.effectiveUntil IS NULL OR v.effectiveUntil > :at)
            ORDER BY v.versionNumber DESC
            """)
    List<CurrencyRateVersion> findEffectiveAt(@Param("currencyId") String currencyId, @Param("at") Instant at);
}
