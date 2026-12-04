package io.unitmesh.payment.admin;

import io.unitmesh.payment.minting.MintDtos;
import io.unitmesh.payment.minting.MintingService;
import io.unitmesh.payment.security.SecurityContextHelper;
import io.unitmesh.payment.security.UnitMeshPrincipal;
import io.unitmesh.payment.shared.api.ApiResponse;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/admin/minting-policies")
@PreAuthorize("hasRole('ADMIN')")
public class AdminMintingPolicyController {

    private final MintingService mintingService;
    private final SecurityContextHelper securityContextHelper;

    public AdminMintingPolicyController(MintingService mintingService, SecurityContextHelper securityContextHelper) {
        this.mintingService = mintingService;
        this.securityContextHelper = securityContextHelper;
    }

    @GetMapping
    public ResponseEntity<ApiResponse<List<MintDtos.MintingPolicyResponse>>> listAll() {
        return ResponseEntity.ok(ApiResponse.ok(mintingService.listAllPoliciesAdmin()));
    }

    @PostMapping
    public ResponseEntity<ApiResponse<MintDtos.MintingPolicyResponse>> create(
            @Valid @RequestBody MintDtos.CreateMintingPolicyRequest request) {
        UnitMeshPrincipal admin = securityContextHelper.requireUserPrincipal();
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok(mintingService.createPolicyAdmin(admin, request)));
    }

    @PatchMapping("/{id}")
    public ResponseEntity<ApiResponse<MintDtos.MintingPolicyResponse>> update(
            @PathVariable String id,
            @Valid @RequestBody MintDtos.UpdateMintingPolicyRequest request) {
        UnitMeshPrincipal admin = securityContextHelper.requireUserPrincipal();
        return ResponseEntity.ok(ApiResponse.ok(mintingService.updatePolicyAdmin(admin, id, request)));
    }
}
