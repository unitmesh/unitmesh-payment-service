package io.unitmesh.payment.ledger;

import io.unitmesh.payment.shared.config.MetricsService;
import io.unitmesh.payment.shared.exception.UnitMeshException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

import java.util.Optional;

/**
 * Single authoritative double-entry ledger posting service.
 * ALL balance changes in UnitMesh flow exclusively through this service.
 */
@Service
public class LedgerPostingService {

    private static final Logger log = LoggerFactory.getLogger(LedgerPostingService.class);

    private final LedgerPostingExecutor executor;
    private final IdempotencyService idempotencyService;
    private final MetricsService metricsService;

    public LedgerPostingService(
            LedgerPostingExecutor executor,
            IdempotencyService idempotencyService,
            MetricsService metricsService) {
        this.executor = executor;
        this.idempotencyService = idempotencyService;
        this.metricsService = metricsService;
    }

    public <T> T post(PostingCommand command, Class<T> responseType) {
        long startNanos = System.nanoTime();
        try {
            idempotencyService.requireIdempotencyKey(command.idempotencyKey());

            // Fast-path idempotency check before acquiring row locks
            Optional<IdempotencyRecord> existing = idempotencyService.findExistingOrConflict(
                    command.principalType(),
                    command.principalId(),
                    command.endpoint(),
                    command.idempotencyKey(),
                    command.requestHash()
            );
            if (existing.isPresent()) {
                return idempotencyService.deserialize(existing.get(), responseType);
            }

            try {
                return executor.executeInTransaction(command, responseType);
            } catch (DataIntegrityViolationException ex) {
                // Concurrent duplicate Idempotency-Key race: transaction rolled back cleanly; check winning record
                Optional<IdempotencyRecord> winner = idempotencyService.findExistingOrConflict(
                        command.principalType(),
                        command.principalId(),
                        command.endpoint(),
                        command.idempotencyKey(),
                        command.requestHash()
                );
                if (winner.isPresent()) {
                    log.debug("Served concurrent idempotency replay for key={}", command.idempotencyKey());
                    return idempotencyService.deserialize(winner.get(), responseType);
                }
                throw ex;
            }
        } catch (UnitMeshException ex) {
            metricsService.recordPostingFailure(ex.getErrorCode().name());
            throw ex;
        } catch (RuntimeException ex) {
            metricsService.recordPostingFailure("INTERNAL_ERROR");
            throw ex;
        } finally {
            metricsService.recordPostingLatency(System.nanoTime() - startNanos);
        }
    }
}
