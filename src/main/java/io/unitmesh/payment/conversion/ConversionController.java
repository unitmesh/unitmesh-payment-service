package io.unitmesh.payment.conversion;

import io.unitmesh.payment.security.SecurityContextHelper;
import io.unitmesh.payment.security.UnitMeshPrincipal;
import io.unitmesh.payment.shared.api.ApiResponse;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/conversions")
public class ConversionController {

    private final ConversionService conversionService;
    private final SecurityContextHelper securityContextHelper;

    public ConversionController(ConversionService conversionService, SecurityContextHelper securityContextHelper) {
        this.conversionService = conversionService;
        this.securityContextHelper = securityContextHelper;
    }

    @PostMapping("/quote")
    public ResponseEntity<ApiResponse<ConversionDtos.QuoteResponse>> quote(
            @Valid @RequestBody ConversionDtos.QuoteRequest request) {
        UnitMeshPrincipal principal = securityContextHelper.requirePrincipal();
        return ResponseEntity.ok(ApiResponse.ok(conversionService.quote(principal, request)));
    }

    @PostMapping
    public ResponseEntity<ApiResponse<ConversionDtos.ConversionResponse>> convert(
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody ConversionDtos.ConversionRequest request) {
        UnitMeshPrincipal principal = securityContextHelper.requirePrincipal();
        return ResponseEntity.ok(ApiResponse.ok(conversionService.convert(principal, request, idempotencyKey)));
    }
}
