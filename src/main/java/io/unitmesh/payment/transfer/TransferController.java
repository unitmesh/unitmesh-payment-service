package io.unitmesh.payment.transfer;

import io.unitmesh.payment.security.SecurityContextHelper;
import io.unitmesh.payment.security.UnitMeshPrincipal;
import io.unitmesh.payment.shared.api.ApiResponse;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/transfers")
public class TransferController {

    private final TransferService transferService;
    private final SecurityContextHelper securityContextHelper;

    public TransferController(TransferService transferService, SecurityContextHelper securityContextHelper) {
        this.transferService = transferService;
        this.securityContextHelper = securityContextHelper;
    }

    @PostMapping
    public ResponseEntity<ApiResponse<TransferDtos.TransferResponse>> transfer(
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody TransferDtos.TransferRequest request) {
        UnitMeshPrincipal principal = securityContextHelper.requirePrincipal();
        return ResponseEntity.ok(ApiResponse.ok(transferService.transfer(principal, request, idempotencyKey)));
    }
}
