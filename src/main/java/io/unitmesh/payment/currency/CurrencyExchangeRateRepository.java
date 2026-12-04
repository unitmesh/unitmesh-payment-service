package io.unitmesh.payment.currency;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface CurrencyExchangeRateRepository extends JpaRepository<CurrencyExchangeRate, String> {

    Optional<CurrencyExchangeRate> findFirstBySourceCurrencyIdAndTargetCurrencyIdOrderByRateVersionDesc(
            String sourceCurrencyId, String targetCurrencyId);

    @Query("""
            SELECT r FROM CurrencyExchangeRate r
            WHERE r.sourceCurrencyId = :sourceId
              AND r.targetCurrencyId = :targetId
              AND r.effectiveFrom <= :at
              AND (r.effectiveUntil IS NULL OR r.effectiveUntil > :at)
            ORDER BY r.rateVersion DESC
            """)
    List<CurrencyExchangeRate> findEffectivePair(
            @Param("sourceId") String sourceId,
            @Param("targetId") String targetId,
            @Param("at") Instant at);

    List<CurrencyExchangeRate> findBySourceCurrencyIdAndTargetCurrencyIdOrderByRateVersionDesc(
            String sourceCurrencyId, String targetCurrencyId);
}
