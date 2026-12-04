package io.unitmesh.payment.shared.money;

import io.unitmesh.payment.shared.exception.ErrorCode;
import io.unitmesh.payment.shared.exception.UnitMeshException;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.Map;

/**
 * Exact fixed-point decimal money utilities. Zero floating-point arithmetic.
 */
public final class MoneyUtils {

    public static final int DB_SCALE = 18;
    public static final MathContext CALC_CONTEXT = new MathContext(38, RoundingMode.HALF_UP);

    private MoneyUtils() {}

    /**
     * Parses a plain decimal string (rejects scientific notation if malformed, null, blank, <= 0)
     * and validates it has no more fractional digits than the currency's decimalPlaces.
     * NEVER silently rounds input amounts.
     */
    public static BigDecimal parseAndValidatePositive(String rawAmount, int decimalPlaces, String currencyCode) {
        if (rawAmount == null || rawAmount.isBlank()) {
            throw new UnitMeshException(ErrorCode.VALIDATION_ERROR, "Amount is required");
        }
        BigDecimal amount;
        try {
            amount = new BigDecimal(rawAmount.trim());
        } catch (NumberFormatException ex) {
            throw new UnitMeshException(ErrorCode.VALIDATION_ERROR, "Invalid decimal amount format: " + rawAmount);
        }
        return validatePositiveAndPrecision(amount, decimalPlaces, currencyCode);
    }

    public static BigDecimal validatePositiveAndPrecision(BigDecimal amount, int decimalPlaces, String currencyCode) {
        if (amount == null || amount.compareTo(BigDecimal.ZERO) <= 0) {
            throw new UnitMeshException(ErrorCode.VALIDATION_ERROR, "Amount must be strictly positive");
        }
        BigDecimal stripped = amount.stripTrailingZeros();
        int actualScale = Math.max(0, stripped.scale());
        if (actualScale > decimalPlaces) {
            throw new UnitMeshException(
                    ErrorCode.INVALID_AMOUNT_PRECISION,
                    "Amount " + amount.toPlainString() + " exceeds maximum " + decimalPlaces + " decimal places for " + currencyCode,
                    Map.of("currency", currencyCode, "maxDecimalPlaces", decimalPlaces, "actualDecimalPlaces", actualScale)
            );
        }
        return amount.setScale(decimalPlaces, RoundingMode.UNNECESSARY);
    }

    public static BigDecimal parsePositiveDecimal(String raw, String fieldName) {
        if (raw == null || raw.isBlank()) {
            throw new UnitMeshException(ErrorCode.VALIDATION_ERROR, fieldName + " is required");
        }
        BigDecimal value;
        try {
            value = new BigDecimal(raw.trim());
        } catch (NumberFormatException ex) {
            throw new UnitMeshException(ErrorCode.VALIDATION_ERROR, "Invalid decimal format for " + fieldName);
        }
        if (value.compareTo(BigDecimal.ZERO) <= 0) {
            throw new UnitMeshException(ErrorCode.VALIDATION_ERROR, fieldName + " must be strictly positive");
        }
        return value;
    }

    /**
     * Formats a monetary amount as a plain decimal string with exact currency decimalPlaces.
     */
    public static String format(BigDecimal amount, int decimalPlaces) {
        if (amount == null) {
            return null;
        }
        return amount.setScale(decimalPlaces, RoundingMode.HALF_UP).toPlainString();
    }

    /**
     * Formats an exchange rate as a plain decimal string without trailing unnecessary zeroes,
     * preserving at least 2 decimal places when fractional or plain integer notation.
     */
    public static String formatRate(BigDecimal rate) {
        if (rate == null) {
            return null;
        }
        BigDecimal stripped = rate.stripTrailingZeros();
        if (stripped.scale() < 0) {
            stripped = stripped.setScale(0, RoundingMode.UNNECESSARY);
        }
        return stripped.toPlainString();
    }

    /**
     * Direct conversion: round_half_up(source * rate, targetDecimalPlaces).
     */
    public static BigDecimal convertDirect(BigDecimal sourceAmount, BigDecimal rate, int targetDecimalPlaces) {
        return sourceAmount.multiply(rate, CALC_CONTEXT)
                .setScale(targetDecimalPlaces, RoundingMode.HALF_UP);
    }

    /**
     * Via-base conversion: apply leg1 and leg2 sequentially with a SINGLE final HALF_UP rounding.
     */
    public static BigDecimal convertViaBase(BigDecimal sourceAmount, BigDecimal leg1Rate, BigDecimal leg2Rate, int targetDecimalPlaces) {
        BigDecimal inBase = sourceAmount.multiply(leg1Rate, CALC_CONTEXT);
        return inBase.multiply(leg2Rate, CALC_CONTEXT)
                .setScale(targetDecimalPlaces, RoundingMode.HALF_UP);
    }

    public static BigDecimal toDbScale(BigDecimal value) {
        if (value == null) {
            return null;
        }
        return value.setScale(DB_SCALE, RoundingMode.HALF_UP);
    }
}
