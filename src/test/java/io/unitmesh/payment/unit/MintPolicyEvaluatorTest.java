package io.unitmesh.payment.unit;

import io.unitmesh.payment.minting.*;
import io.unitmesh.payment.shared.exception.ErrorCode;
import io.unitmesh.payment.shared.exception.UnitMeshException;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MintPolicyEvaluatorTest {

    private final MintPolicyEvaluator evaluator = new MintPolicyEvaluator();

    @Test
    void enforcesPerTransactionAndDailyLimits() {
        Instant now = Instant.now();
        List<MintingPolicy> policies = List.of(
                new MintingPolicy("p1", null, null, PolicyScope.PLATFORM, MintLimitType.PER_TRANSACTION, new BigDecimal("1000"), null, PolicyStatus.ACTIVE, now),
                new MintingPolicy("p2", null, null, PolicyScope.PLATFORM, MintLimitType.DAILY, new BigDecimal("2500"), 86400L, PolicyStatus.ACTIVE, now)
        );
        MintPolicyEvaluator.UsageSnapshot usage = new MintPolicyEvaluator.UsageSnapshot(
                new BigDecimal("2000"), new BigDecimal("2000"), new BigDecimal("2000"), new BigDecimal("2000"));

        // 500 fits both per-tx (<=1000) and daily (2000+500 <= 2500)
        assertThatCode(() -> evaluator.evaluateOrThrow(policies, usage, new BigDecimal("500"), 2))
                .doesNotThrowAnyException();

        // 600 violates daily limit
        assertThatThrownBy(() -> evaluator.evaluateOrThrow(policies, usage, new BigDecimal("600"), 2))
                .isInstanceOf(UnitMeshException.class)
                .extracting(e -> ((UnitMeshException) e).getErrorCode())
                .isEqualTo(ErrorCode.MINT_LIMIT_EXCEEDED);

        // 1200 violates per-transaction limit
        MintPolicyEvaluator.UsageSnapshot emptyUsage = new MintPolicyEvaluator.UsageSnapshot(
                BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO);
        assertThatThrownBy(() -> evaluator.evaluateOrThrow(policies, emptyUsage, new BigDecimal("1200"), 2))
                .isInstanceOf(UnitMeshException.class)
                .extracting(e -> ((UnitMeshException) e).getErrorCode())
                .isEqualTo(ErrorCode.MINT_LIMIT_EXCEEDED);
    }

    @Test
    void currencyUnlimitedOverridesPlatformDefaultCap() {
        Instant now = Instant.now();
        List<MintingPolicy> policies = List.of(
                new MintingPolicy("p1", null, null, PolicyScope.PLATFORM, MintLimitType.PER_TRANSACTION, new BigDecimal("100"), null, PolicyStatus.ACTIVE, now),
                new MintingPolicy("p2", "ccy-1", null, PolicyScope.CURRENCY, MintLimitType.UNLIMITED, null, null, PolicyStatus.ACTIVE, now)
        );
        MintPolicyEvaluator.UsageSnapshot usage = new MintPolicyEvaluator.UsageSnapshot(
                BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO);

        assertThatCode(() -> evaluator.evaluateOrThrow(policies, usage, new BigDecimal("9999999"), 2))
                .doesNotThrowAnyException();
    }

    @Test
    void enforcesMonthlyPerUserAndPerCurrencyLimits() {
        Instant now = Instant.now();
        List<MintingPolicy> policies = List.of(
                new MintingPolicy("m1", null, null, PolicyScope.PLATFORM, MintLimitType.MONTHLY, new BigDecimal("5000"), 2592000L, PolicyStatus.ACTIVE, now),
                new MintingPolicy("u1", null, "u-1", PolicyScope.USER, MintLimitType.PER_USER, new BigDecimal("3000"), null, PolicyStatus.ACTIVE, now),
                new MintingPolicy("c1", "ccy-1", null, PolicyScope.CURRENCY, MintLimitType.PER_CURRENCY, new BigDecimal("10000"), null, PolicyStatus.ACTIVE, now)
        );
        MintPolicyEvaluator.UsageSnapshot usage = new MintPolicyEvaluator.UsageSnapshot(
                BigDecimal.ZERO, new BigDecimal("1000"), new BigDecimal("2900"), new BigDecimal("5000"));

        assertThatThrownBy(() -> evaluator.evaluateOrThrow(policies, usage, new BigDecimal("200"), 2))
                .isInstanceOf(UnitMeshException.class)
                .hasMessageContaining("PER_USER");
    }
}
