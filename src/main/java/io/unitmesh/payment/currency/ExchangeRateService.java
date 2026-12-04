package io.unitmesh.payment.currency;

import io.unitmesh.payment.outbox.OutboxService;
import io.unitmesh.payment.shared.exception.ErrorCode;
import io.unitmesh.payment.shared.exception.UnitMeshException;
import io.unitmesh.payment.shared.money.MoneyUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.*;

@Service
public class ExchangeRateService {

    private final CurrencyRepository currencyRepository;
    private final CurrencyRateVersionRepository rateVersionRepository;
    private final CurrencyExchangeRateRepository exchangeRateRepository;
    private final OutboxService outboxService;

    public ExchangeRateService(
            CurrencyRepository currencyRepository,
            CurrencyRateVersionRepository rateVersionRepository,
            CurrencyExchangeRateRepository exchangeRateRepository,
            OutboxService outboxService) {
        this.currencyRepository = currencyRepository;
        this.rateVersionRepository = rateVersionRepository;
        this.exchangeRateRepository = exchangeRateRepository;
        this.outboxService = outboxService;
    }

    /**
     * Resolves the effective exchange rate from source to target at the given instant.
     * Direct rate preferred; otherwise routes via the base currency with exact leg1 & leg2 rates
     * so conversion performs a SINGLE final rounding.
     */
    public ExchangeRateResolution resolveRate(Currency source, Currency target, Instant at) {
        if (source.getId().equals(target.getId())) {
            return new ExchangeRateResolution(source, target, BigDecimal.ONE, 1, false, BigDecimal.ONE, null, at);
        }

        // 1. Direct pair rate
        List<CurrencyExchangeRate> directList = exchangeRateRepository.findEffectivePair(source.getId(), target.getId(), at);
        if (!directList.isEmpty()) {
            CurrencyExchangeRate direct = directList.getFirst();
            return new ExchangeRateResolution(
                    source,
                    target,
                    direct.getRate(),
                    direct.getRateVersion(),
                    false,
                    direct.getRate(),
                    null,
                    at
            );
        }

        // 2. Via-base currency routing: source -> base AND base -> target
        Currency base = currencyRepository.findByBaseCurrencyTrue()
                .orElseThrow(() -> new UnitMeshException(ErrorCode.NO_RATE_AVAILABLE, "No base currency configured for via-base routing"));

        if (!source.getId().equals(base.getId()) && !target.getId().equals(base.getId())) {
            List<CurrencyExchangeRate> leg1List = exchangeRateRepository.findEffectivePair(source.getId(), base.getId(), at);
            List<CurrencyExchangeRate> leg2List = exchangeRateRepository.findEffectivePair(base.getId(), target.getId(), at);

            BigDecimal leg1 = !leg1List.isEmpty() ? leg1List.getFirst().getRate() : resolveRateToBase(source, at).orElse(null);
            BigDecimal leg2 = !leg2List.isEmpty() ? leg2List.getFirst().getRate() : resolveBaseToTarget(target, at).orElse(null);

            if (leg1 != null && leg2 != null) {
                BigDecimal combined = leg1.multiply(leg2, MoneyUtils.CALC_CONTEXT).setScale(MoneyUtils.DB_SCALE, RoundingMode.HALF_UP);
                int version = (!leg1List.isEmpty() ? leg1List.getFirst().getRateVersion() : 1) * 1000
                        + (!leg2List.isEmpty() ? leg2List.getFirst().getRateVersion() : 1);
                return new ExchangeRateResolution(source, target, combined, version, true, leg1, leg2, at);
            }
        }

        // 3. Fallback via currency_rate_versions when one side is base
        if (target.getId().equals(base.getId())) {
            Optional<BigDecimal> r = resolveRateToBase(source, at);
            if (r.isPresent()) {
                int ver = rateVersionRepository.findEffectiveAt(source.getId(), at)
                        .stream().findFirst().map(CurrencyRateVersion::getVersionNumber).orElse(1);
                return new ExchangeRateResolution(source, target, r.get(), ver, false, r.get(), null, at);
            }
        }
        if (source.getId().equals(base.getId())) {
            Optional<BigDecimal> r = resolveBaseToTarget(target, at);
            if (r.isPresent()) {
                int ver = rateVersionRepository.findEffectiveAt(target.getId(), at)
                        .stream().findFirst().map(CurrencyRateVersion::getVersionNumber).orElse(1);
                return new ExchangeRateResolution(source, target, r.get(), ver, false, r.get(), null, at);
            }
        }

        throw new UnitMeshException(
                ErrorCode.NO_RATE_AVAILABLE,
                "No effective exchange rate available for " + source.getCode() + " -> " + target.getCode()
        );
    }

    public Optional<BigDecimal> resolveRateToBase(Currency currency, Instant at) {
        if (currency.isBaseCurrency()) {
            return Optional.of(BigDecimal.ONE);
        }
        List<CurrencyRateVersion> versions = rateVersionRepository.findEffectiveAt(currency.getId(), at);
        if (!versions.isEmpty()) {
            return Optional.of(versions.getFirst().getRateToBase());
        }
        Optional<Currency> base = currencyRepository.findByBaseCurrencyTrue();
        if (base.isPresent()) {
            List<CurrencyExchangeRate> direct = exchangeRateRepository.findEffectivePair(currency.getId(), base.get().getId(), at);
            if (!direct.isEmpty()) {
                return Optional.of(direct.getFirst().getRate());
            }
        }
        return Optional.empty();
    }

    private Optional<BigDecimal> resolveBaseToTarget(Currency target, Instant at) {
        return resolveRateToBase(target, at)
                .map(rateToBase -> BigDecimal.ONE.divide(rateToBase, MoneyUtils.DB_SCALE, RoundingMode.HALF_UP));
    }

    /**
     * Records a new versioned rateToBase for a currency (1 unit of currency = rateToBase units of base),
     * and updates bidirectional exchange rate pairs with the base currency.
     */
    @Transactional
    public CurrencyRateVersion recordRateToBase(Currency currency, BigDecimal rateToBase, String actorId, boolean emitOutbox) {
        if (rateToBase == null || rateToBase.compareTo(BigDecimal.ZERO) <= 0) {
            throw new UnitMeshException(ErrorCode.VALIDATION_ERROR, "Rate to base must be strictly positive");
        }
        Instant now = Instant.now();

        // Close previous active version
        List<CurrencyRateVersion> activeVersions = rateVersionRepository.findEffectiveAt(currency.getId(), now);
        for (CurrencyRateVersion prev : activeVersions) {
            prev.setEffectiveUntil(now);
            rateVersionRepository.save(prev);
        }

        int nextVersion = rateVersionRepository.findFirstByCurrencyIdOrderByVersionNumberDesc(currency.getId())
                .map(v -> v.getVersionNumber() + 1)
                .orElse(1);

        CurrencyRateVersion saved = rateVersionRepository.save(new CurrencyRateVersion(
                UUID.randomUUID().toString(),
                currency.getId(),
                nextVersion,
                MoneyUtils.toDbScale(rateToBase),
                now,
                null,
                actorId,
                now
        ));

        // Synchronize bidirectional pair with base currency if not itself the base
        currencyRepository.findByBaseCurrencyTrue().ifPresent(base -> {
            if (!base.getId().equals(currency.getId())) {
                savePairRateVersion(currency, base, rateToBase, actorId, now);
                BigDecimal inverse = BigDecimal.ONE.divide(rateToBase, MoneyUtils.DB_SCALE, RoundingMode.HALF_UP);
                savePairRateVersion(base, currency, inverse, actorId, now);
            }
        });

        if (emitOutbox) {
            outboxService.enqueue("CURRENCY", currency.getId(), "currency.rate.updated", Map.of(
                    "currencyId", currency.getId(),
                    "currencyCode", currency.getCode(),
                    "rateToBase", MoneyUtils.formatRate(rateToBase),
                    "rateVersion", nextVersion,
                    "effectiveFrom", now.toString()
            ));
        }

        return saved;
    }

    /**
     * Admin endpoint to configure an explicit exchange rate between source and target currencies.
     */
    @Transactional
    public CurrencyExchangeRate configureDirectPairRate(Currency source, Currency target, BigDecimal rate, boolean setInverse, String actorId) {
        if (source.getId().equals(target.getId())) {
            throw new UnitMeshException(ErrorCode.VALIDATION_ERROR, "Source and target currencies must differ");
        }
        if (rate == null || rate.compareTo(BigDecimal.ZERO) <= 0) {
            throw new UnitMeshException(ErrorCode.VALIDATION_ERROR, "Exchange rate must be strictly positive");
        }
        Instant now = Instant.now();
        CurrencyExchangeRate saved = savePairRateVersion(source, target, rate, actorId, now);

        if (setInverse) {
            BigDecimal inverse = BigDecimal.ONE.divide(rate, MoneyUtils.DB_SCALE, RoundingMode.HALF_UP);
            savePairRateVersion(target, source, inverse, actorId, now);
        }

        // Also keep currency_rate_versions in sync if target is base currency
        if (target.isBaseCurrency()) {
            List<CurrencyRateVersion> activeVersions = rateVersionRepository.findEffectiveAt(source.getId(), now);
            for (CurrencyRateVersion prev : activeVersions) {
                prev.setEffectiveUntil(now);
                rateVersionRepository.save(prev);
            }
            int nextV = rateVersionRepository.findFirstByCurrencyIdOrderByVersionNumberDesc(source.getId())
                    .map(v -> v.getVersionNumber() + 1)
                    .orElse(1);
            rateVersionRepository.save(new CurrencyRateVersion(
                    UUID.randomUUID().toString(),
                    source.getId(),
                    nextV,
                    MoneyUtils.toDbScale(rate),
                    now,
                    null,
                    actorId,
                    now
            ));
        }

        outboxService.enqueue("CURRENCY", source.getId(), "currency.rate.updated", Map.of(
                "sourceCurrency", source.getCode(),
                "targetCurrency", target.getCode(),
                "rate", MoneyUtils.formatRate(rate),
                "rateVersion", saved.getRateVersion(),
                "effectiveFrom", now.toString()
        ));

        return saved;
    }

    private CurrencyExchangeRate savePairRateVersion(Currency source, Currency target, BigDecimal rate, String actorId, Instant now) {
        List<CurrencyExchangeRate> active = exchangeRateRepository.findEffectivePair(source.getId(), target.getId(), now);
        for (CurrencyExchangeRate prev : active) {
            prev.setEffectiveUntil(now);
            exchangeRateRepository.save(prev);
        }
        int nextVersion = exchangeRateRepository
                .findFirstBySourceCurrencyIdAndTargetCurrencyIdOrderByRateVersionDesc(source.getId(), target.getId())
                .map(r -> r.getRateVersion() + 1)
                .orElse(1);

        return exchangeRateRepository.save(new CurrencyExchangeRate(
                UUID.randomUUID().toString(),
                source.getId(),
                target.getId(),
                MoneyUtils.toDbScale(rate),
                nextVersion,
                now,
                null,
                actorId,
                now
        ));
    }
}
