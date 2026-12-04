package io.unitmesh.payment.unit;

import io.unitmesh.payment.conversion.ConversionService;
import io.unitmesh.payment.currency.*;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

class ConversionMathTest {

    @Test
    void directConversionAppliesHalfUpRoundingToTargetScale() {
        Instant now = Instant.now();
        Currency hts = new Currency("c1", "HTS", "UnitMesh HTS", "HTS", 2, CurrencyType.SYSTEM, null, true, null, true, CurrencyStatus.ACTIVE, now);
        Currency umc = new Currency("c2", "UMC", "UnitMesh Core Unit", "UMC", 6, CurrencyType.SYSTEM, null, false, null, true, CurrencyStatus.ACTIVE, now);
        Currency ump = new Currency("c4", "UMP", "UnitMesh Point", "UMP", 0, CurrencyType.SYSTEM, null, false, null, true, CurrencyStatus.ACTIVE, now);

        ExchangeRateResolution htsToUmc = new ExchangeRateResolution(
                hts, umc, new BigDecimal("0.100000"), 1, false, new BigDecimal("0.100000"), null, now);
        assertThat(ConversionService.computeTargetAmount(new BigDecimal("100.00"), htsToUmc, 6))
                .isEqualByComparingTo("10.000000");

        // Half-up midpoint: 1.00 * 100.5 = 100.5 -> 101 UMP (0 dp)
        ExchangeRateResolution htsToUmp = new ExchangeRateResolution(
                hts, ump, new BigDecimal("100.5"), 1, false, new BigDecimal("100.5"), null, now);
        assertThat(ConversionService.computeTargetAmount(new BigDecimal("1.00"), htsToUmp, 0))
                .isEqualByComparingTo("101");
    }

    @Test
    void viaBaseConversionAppliesSingleFinalHalfUpRounding() {
        Instant now = Instant.now();
        Currency umt = new Currency("c5", "UMT", "UnitMesh Utility Unit", "UMT", 4, CurrencyType.SYSTEM, null, false, null, true, CurrencyStatus.ACTIVE, now);
        Currency umc = new Currency("c2", "UMC", "UnitMesh Core Unit", "UMC", 6, CurrencyType.SYSTEM, null, false, null, true, CurrencyStatus.ACTIVE, now);

        // UMT -> HTS (2.50) -> UMC (0.100000) => 12.3400 * 2.50 * 0.10 = 3.085000 UMC
        ExchangeRateResolution umtToUmc = new ExchangeRateResolution(
                umt, umc, new BigDecimal("0.25"), 1001, true, new BigDecimal("2.50"), new BigDecimal("0.10"), now);
        assertThat(ConversionService.computeTargetAmount(new BigDecimal("12.3400"), umtToUmc, 6))
                .isEqualByComparingTo("3.085000");
    }
}
