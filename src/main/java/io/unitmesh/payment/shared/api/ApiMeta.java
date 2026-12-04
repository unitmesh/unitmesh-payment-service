package io.unitmesh.payment.shared.api;

import com.fasterxml.jackson.annotation.JsonInclude;
import org.slf4j.MDC;
import org.springframework.data.domain.Page;

import java.time.Instant;
import java.util.UUID;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record ApiMeta(
        String requestId,
        Instant timestamp,
        Integer page,
        Integer size,
        Long totalElements,
        Integer totalPages
) {
    public static ApiMeta now() {
        String reqId = MDC.get("requestId");
        return new ApiMeta(reqId != null ? reqId : UUID.randomUUID().toString(), Instant.now(), null, null, null, null);
    }

    public static ApiMeta fromPage(Page<?> page) {
        String reqId = MDC.get("requestId");
        return new ApiMeta(
                reqId != null ? reqId : UUID.randomUUID().toString(),
                Instant.now(),
                page.getNumber(),
                page.getSize(),
                page.getTotalElements(),
                page.getTotalPages()
        );
    }
}
