package io.unitmesh.payment.admin;

import io.unitmesh.payment.currency.CurrencyDtos;
import io.unitmesh.payment.currency.CurrencyService;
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
@RequestMapping("/api/v1/admin/currencies")
@PreAuthorize("hasRole('ADMIN')")
public class AdminCurrencyController {

    private final CurrencyService currencyService;
    private final SecurityContextHelper securityContextHelper;

    public AdminCurrencyController(CurrencyService currencyService, SecurityContextHelper securityContextHelper) {
        this.currencyService = currencyService;
        this.securityContextHelper = securityContextHelper;
    }

    @GetMapping
    public ResponseEntity<ApiResponse<List<CurrencyDtos.CurrencyResponse>>> listAll() {
        return ResponseEntity.ok(ApiResponse.ok(currencyService.listAllCurrenciesAdmin()));
    }

    @PostMapping
    public ResponseEntity<ApiResponse<CurrencyDtos.CurrencyResponse>> createSystemCurrency(
            @Valid @RequestBody CurrencyDtos.AdminCreateCurrencyRequest request) {
        UnitMeshPrincipal admin = securityContextHelper.requireUserPrincipal();
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok(currencyService.adminCreateSystemCurrency(admin, request)));
    }

    @PatchMapping("/{id}")
    public ResponseEntity<ApiResponse<CurrencyDtos.CurrencyResponse>> updateCurrency(
            @PathVariable String id,
            @Valid @RequestBody CurrencyDtos.AdminUpdateCurrencyRequest request) {
        UnitMeshPrincipal admin = securityContextHelper.requireUserPrincipal();
        return ResponseEntity.ok(ApiResponse.ok(currencyService.adminUpdateCurrency(admin, id, request)));
    }

    @PostMapping("/rates")
    public ResponseEntity<ApiResponse<CurrencyDtos.CurrencyRateResponse>> configureRate(
            @Valid @RequestBody CurrencyDtos.ConfigureRateRequest request) {
        UnitMeshPrincipal admin = securityContextHelper.requireUserPrincipal();
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok(currencyService.adminConfigureRate(admin, request)));
    }
}
