package io.unitmesh.payment.audit;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * Append-only audit writer. Uses REQUIRES_NEW and catches all exceptions so
 * audit failures are logged and NEVER roll back financial postings.
 */
@Service
public class AuditService {

    private static final Logger log = LoggerFactory.getLogger(AuditService.class);

    private final PaymentAuditLogRepository repository;
    private final ObjectMapper objectMapper;

    public AuditService(PaymentAuditLogRepository repository, ObjectMapper objectMapper) {
        this.repository = repository;
        this.objectMapper = objectMapper;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void record(String actorType, String actorId, String action, String targetType, String targetId, Map<String, Object> metadata) {
        try {
            String ip = null;
            String userAgent = null;
            if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attrs) {
                HttpServletRequest req = attrs.getRequest();
                String forwarded = req.getHeader("X-Forwarded-For");
                ip = (forwarded != null && !forwarded.isBlank()) ? forwarded.split(",")[0].trim() : req.getRemoteAddr();
                userAgent = req.getHeader("User-Agent");
                if (userAgent != null && userAgent.length() > 512) {
                    userAgent = userAgent.substring(0, 512);
                }
            }
            String metadataJson = metadata != null ? objectMapper.writeValueAsString(metadata) : null;
            PaymentAuditLog entry = new PaymentAuditLog(
                    UUID.randomUUID().toString(),
                    actorType != null ? actorType : "SYSTEM",
                    actorId,
                    action,
                    targetType,
                    targetId,
                    ip,
                    userAgent,
                    metadataJson,
                    Instant.now()
            );
            repository.save(entry);
        } catch (Exception ex) {
            log.error("Failed to persist audit log action={} targetType={} targetId={}: {}",
                    action, targetType, targetId, ex.getMessage());
        }
    }
}
