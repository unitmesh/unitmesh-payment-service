package io.unitmesh.payment.minting;

import io.unitmesh.payment.security.SecurityContextHelper;
import io.unitmesh.payment.security.UnitMeshPrincipal;
import io.unitmesh.payment.shared.api.ApiResponse;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/mint")
public class MintController {

    private final MintingService mintingService;
    private final SecurityContextHelper securityContextHelper;

    public MintController(MintingService mintingService, SecurityContextHelper securityContextHelper) {
        this.mintingService = mintingService;
        this.securityContextHelper = securityContextHelper;
    }

    @PostMapping
    public ResponseEntity<ApiResponse<MintDtos.MintResponse>> mint(
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody MintDtos.MintRequest request) {
        UnitMeshPrincipal principal = securityContextHelper.requireUserPrincipal();
        MintDtos.MintResponse response = mintingService.mint(principal, request, idempotencyKey);
        return ResponseEntity.ok(ApiResponse.ok(response));
    }

    @GetMapping("/limits")
    public ResponseEntity<ApiResponse<MintDtos.MintLimitsResponse>> getLimits(
            @RequestParam String accountId) {
        UnitMeshPrincipal principal = securityContextHelper.requirePrincipal();
        return ResponseEntity.ok(ApiResponse.ok(mintingService.getMintLimits(principal, accountId)));
    }
}
