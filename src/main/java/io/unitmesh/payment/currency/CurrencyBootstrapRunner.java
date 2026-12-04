package io.unitmesh.payment.currency;

import io.unitmesh.payment.shared.config.PaymentProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Idempotent production first-run bootstrap for the base currency via UNITMESH_BOOTSTRAP_BASE_CURRENCY
 * when no currencies exist yet in the database.
 */
@Component
public class CurrencyBootstrapRunner implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(CurrencyBootstrapRunner.class);

    private final PaymentProperties properties;
    private final CurrencyRepository currencyRepository;
    private final CurrencyService currencyService;
    private final ExchangeRateService exchangeRateService;

    public CurrencyBootstrapRunner(
            PaymentProperties properties,
            CurrencyRepository currencyRepository,
            CurrencyService currencyService,
            ExchangeRateService exchangeRateService) {
        this.properties = properties;
        this.currencyRepository = currencyRepository;
        this.currencyService = currencyService;
        this.exchangeRateService = exchangeRateService;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        String code = properties.getBootstrap().getBaseCurrencyCode();
        if (code == null || code.isBlank()) {
            return;
        }
        if (currencyRepository.count() > 0) {
            return;
        }
        String normalizedCode = code.trim().toUpperCase();
        Instant now = Instant.now();
        Currency base = new Currency(
                UUID.randomUUID().toString(),
                normalizedCode,
                properties.getBootstrap().getBaseCurrencyName(),
                properties.getBootstrap().getBaseCurrencySymbol(),
                properties.getBootstrap().getBaseCurrencyDecimals(),
                CurrencyType.SYSTEM,
                null,
                true,
                null,
                true,
                CurrencyStatus.ACTIVE,
                now
        );
        currencyRepository.saveAndFlush(base);
        currencyService.ensureSystemLedgerAccounts(base, now);
        exchangeRateService.recordRateToBase(base, BigDecimal.ONE, null, false);
        log.info("Bootstrapped initial base currency: {} ({} decimal places)", normalizedCode, base.getDecimalPlaces());
    }
}
