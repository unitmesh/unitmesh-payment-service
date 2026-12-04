package io.unitmesh.payment.shared.config;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.springframework.stereotype.Service;

import java.time.Duration;

@Service
public class MetricsService {

    private final MeterRegistry registry;
    private final Timer postingLatencyTimer;
    private final Counter idempotencyHitsCounter;
    private final Counter rateLimitRejectsCounter;

    public MetricsService(MeterRegistry registry) {
        this.registry = registry;
        this.postingLatencyTimer = Timer.builder("unitmesh.ledger.posting.latency")
                .description("Latency of double-entry ledger posting transactions")
                .register(registry);
        this.idempotencyHitsCounter = Counter.builder("unitmesh.idempotency.hits")
                .description("Number of idempotent replays served from stored records")
                .register(registry);
        this.rateLimitRejectsCounter = Counter.builder("unitmesh.ratelimit.rejects")
                .description("Number of requests rejected by rate limiting")
                .register(registry);
    }

    public void recordPostingLatency(long nanos) {
        postingLatencyTimer.record(Duration.ofNanos(nanos));
    }

    public void recordPostingFailure(String errorCode) {
        Counter.builder("unitmesh.ledger.posting.failures")
                .description("Number of failed ledger postings by error code")
                .tag("code", errorCode != null ? errorCode : "UNKNOWN")
                .register(registry)
                .increment();
    }

    public void recordIdempotencyHit() {
        idempotencyHitsCounter.increment();
    }

    public void recordRateLimitReject() {
        rateLimitRejectsCounter.increment();
    }
}
