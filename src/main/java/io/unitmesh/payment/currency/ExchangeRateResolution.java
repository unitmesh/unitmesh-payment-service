package io.unitmesh.payment.currency;

import java.math.BigDecimal;
import java.time.Instant;

public record ExchangeRateResolution(
        Currency sourceCurrency,
        Currency targetCurrency,
        BigDecimal effectiveRate,
        int rateVersion,
        boolean viaBase,
        BigDecimal leg1Rate,
        BigDecimal leg2Rate,
        Instant resolvedAt
) {}
