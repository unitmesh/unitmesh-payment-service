package io.unitmesh.payment.ledger;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface IdempotencyRecordRepository extends JpaRepository<IdempotencyRecord, String> {
    Optional<IdempotencyRecord> findByPrincipalTypeAndPrincipalIdAndEndpointAndIdemKey(
            String principalType,
            String principalId,
            String endpoint,
            String idemKey);
}
