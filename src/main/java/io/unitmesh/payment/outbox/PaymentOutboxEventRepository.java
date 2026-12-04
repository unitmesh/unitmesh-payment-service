package io.unitmesh.payment.outbox;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;

public interface PaymentOutboxEventRepository extends JpaRepository<PaymentOutboxEvent, String> {

    @Query("SELECT e FROM PaymentOutboxEvent e WHERE e.status = 'PENDING' AND e.availableAt <= :now ORDER BY e.createdAt ASC")
    List<PaymentOutboxEvent> findDueEvents(@Param("now") Instant now, Pageable pageable);

    long countByStatus(String status);
}
