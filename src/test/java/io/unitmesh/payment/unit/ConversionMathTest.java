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
        Currency usd = new Currency("u1", "USD", "US Dollar", "$", 2, CurrencyType.SYSTEM, null, true, null, true, CurrencyStatus.ACTIVE, now);
        Currency eur = new Currency("e1", "EUR", "Euro", "€", 2, CurrencyType.SYSTEM, null, false, null, true, CurrencyStatus.ACTIVE, now);
        Currency jpy = new Currency("j1", "JPY", "Japanese Yen", "¥", 0, CurrencyType.SYSTEM, null, false, null, true, CurrencyStatus.ACTIVE, now);

        ExchangeRateResolution usdToEur = new ExchangeRateResolution(
                usd, eur, new BigDecimal("0.925925925925925926"), 1, false, new BigDecimal("0.925925925925925926"), null, now);
        assertThat(ConversionService.computeTargetAmount(new BigDecimal("100.00"), usdToEur, 2))
                .isEqualByComparingTo("92.59");

        // Half-up midpoint: 1.00 * 150.5 = 150.5 -> 151 JPY (0 dp)
        ExchangeRateResolution usdToJpy = new ExchangeRateResolution(
                usd, jpy, new BigDecimal("150.5"), 1, false, new BigDecimal("150.5"), null, now);
        assertThat(ConversionService.computeTargetAmount(new BigDecimal("1.00"), usdToJpy, 0))
                .isEqualByComparingTo("151");
    }

    @Test
    void viaBaseConversionAppliesSingleFinalHalfUpRounding() {
        Instant now = Instant.now();
        Currency eur = new Currency("e1", "EUR", "Euro", "€", 2, CurrencyType.SYSTEM, null, false, null, true, CurrencyStatus.ACTIVE, now);
        Currency umc = new Currency("m1", "UMC", "UnitMesh Coin", "UMC", 6, CurrencyType.SYSTEM, null, false, null, true, CurrencyStatus.ACTIVE, now);

        // EUR -> USD (1.08) -> UMC (1.000000)
        ExchangeRateResolution eurToUmc = new ExchangeRateResolution(
                eur, umc, new BigDecimal("1.08"), 1001, true, new BigDecimal("1.08"), new BigDecimal("1.00"), now);
        assertThat(ConversionService.computeTargetAmount(new BigDecimal("12.34"), eurToUmc, 6))
                .isEqualByComparingTo("13.327200");
    }
}
