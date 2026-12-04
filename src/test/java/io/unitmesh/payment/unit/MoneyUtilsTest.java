package io.unitmesh.payment.unit;

import io.unitmesh.payment.shared.exception.ErrorCode;
import io.unitmesh.payment.shared.exception.UnitMeshException;
import io.unitmesh.payment.shared.money.MoneyUtils;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MoneyUtilsTest {

    @Test
    void parsesValidAmountsWithinCurrencyPrecision() {
        assertThat(MoneyUtils.parseAndValidatePositive("2500.00", 2, "HTS")).isEqualByComparingTo("2500.00");
        assertThat(MoneyUtils.parseAndValidatePositive("100", 0, "UMP")).isEqualByComparingTo("100");
        assertThat(MoneyUtils.parseAndValidatePositive("1.123456", 6, "UMC")).isEqualByComparingTo("1.123456");
        assertThat(MoneyUtils.parseAndValidatePositive("4.2500", 4, "UMT")).isEqualByComparingTo("4.2500");
        // Trailing zeros beyond scale are mathematically equivalent and accepted
        assertThat(MoneyUtils.parseAndValidatePositive("10.5000", 2, "HTS")).isEqualByComparingTo("10.50");
    }

    @Test
    void rejectsExcessFractionalDigitsNeverSilentlyRounds() {
        assertThatThrownBy(() -> MoneyUtils.parseAndValidatePositive("10.005", 2, "HTS"))
                .isInstanceOf(UnitMeshException.class)
                .extracting(e -> ((UnitMeshException) e).getErrorCode())
                .isEqualTo(ErrorCode.INVALID_AMOUNT_PRECISION);

        assertThatThrownBy(() -> MoneyUtils.parseAndValidatePositive("100.5", 0, "UMP"))
                .isInstanceOf(UnitMeshException.class)
                .extracting(e -> ((UnitMeshException) e).getErrorCode())
                .isEqualTo(ErrorCode.INVALID_AMOUNT_PRECISION);
    }

    @Test
    void rejectsZeroAndNegativeAmounts() {
        assertThatThrownBy(() -> MoneyUtils.parseAndValidatePositive("0", 2, "HTS"))
                .isInstanceOf(UnitMeshException.class)
                .extracting(e -> ((UnitMeshException) e).getErrorCode())
                .isEqualTo(ErrorCode.VALIDATION_ERROR);

        assertThatThrownBy(() -> MoneyUtils.parseAndValidatePositive("-50.00", 2, "HTS"))
                .isInstanceOf(UnitMeshException.class)
                .extracting(e -> ((UnitMeshException) e).getErrorCode())
                .isEqualTo(ErrorCode.VALIDATION_ERROR);
    }

    @Test
    void formatsPlainDecimalStringWithoutScientificNotation() {
        assertThat(MoneyUtils.format(new BigDecimal("1000000"), 2)).isEqualTo("1000000.00");
        assertThat(MoneyUtils.format(new BigDecimal("0.000001"), 6)).isEqualTo("0.000001");
        assertThat(MoneyUtils.format(new BigDecimal("25000"), 0)).isEqualTo("25000");
    }

    @Test
    void conversionHalfUpAndSingleFinalRoundingViaBase() {
        // Direct HALF_UP: 1.00 * 1.005 = 1.005 -> 1.01
        assertThat(MoneyUtils.convertDirect(new BigDecimal("1.00"), new BigDecimal("1.005"), 2))
                .isEqualByComparingTo("1.01");

        // Via-base single final rounding:
        // 5 UMC -> HTS (10.00) -> UMP (100) = 5000 UMP (0 dp)
        assertThat(MoneyUtils.convertViaBase(new BigDecimal("5.000000"), new BigDecimal("10.00"), new BigDecimal("100"), 0))
                .isEqualByComparingTo("5000");

        // Fractional rounding only once at the end:
        // 1.00 * 1.004 * 1.004 = 1.008016 -> 1.01 (whereas rounding intermediate would give 1.00 * 1.004 = 1.00!)
        assertThat(MoneyUtils.convertViaBase(new BigDecimal("1.00"), new BigDecimal("1.004"), new BigDecimal("1.004"), 2))
                .isEqualByComparingTo("1.01");
    }
}
