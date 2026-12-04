package io.unitmesh.payment.audit;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PaymentAuditLogRepository extends JpaRepository<PaymentAuditLog, String> {
    Page<PaymentAuditLog> findByActionContainingIgnoreCase(String action, Pageable pageable);
    Page<PaymentAuditLog> findByActorId(String actorId, Pageable pageable);
}
