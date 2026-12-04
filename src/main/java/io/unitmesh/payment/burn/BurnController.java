package io.unitmesh.payment.burn;

import io.unitmesh.payment.security.SecurityContextHelper;
import io.unitmesh.payment.security.UnitMeshPrincipal;
import io.unitmesh.payment.shared.api.ApiResponse;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/burn")
public class BurnController {

    private final BurnService burnService;
    private final SecurityContextHelper securityContextHelper;

    public BurnController(BurnService burnService, SecurityContextHelper securityContextHelper) {
        this.burnService = burnService;
        this.securityContextHelper = securityContextHelper;
    }

    @PostMapping
    public ResponseEntity<ApiResponse<BurnDtos.BurnResponse>> burn(
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody BurnDtos.BurnRequest request) {
        UnitMeshPrincipal principal = securityContextHelper.requireUserPrincipal();
        return ResponseEntity.ok(ApiResponse.ok(burnService.burn(principal, request, idempotencyKey)));
    }
}
