package io.unitmesh.payment.currency;

import io.unitmesh.payment.security.SecurityContextHelper;
import io.unitmesh.payment.security.UnitMeshPrincipal;
import io.unitmesh.payment.shared.api.ApiResponse;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/currencies")
public class CurrencyController {

    private final CurrencyService currencyService;
    private final SecurityContextHelper securityContextHelper;

    public CurrencyController(CurrencyService currencyService, SecurityContextHelper securityContextHelper) {
        this.currencyService = currencyService;
        this.securityContextHelper = securityContextHelper;
    }

    @GetMapping
    public ResponseEntity<ApiResponse<List<CurrencyDtos.CurrencyResponse>>> listCurrencies(
            @RequestParam(required = false) String type) {
        return ResponseEntity.ok(ApiResponse.ok(currencyService.listActiveCurrencies(type)));
    }

    @PostMapping
    public ResponseEntity<ApiResponse<CurrencyDtos.CurrencyResponse>> createCustomCurrency(
            @Valid @RequestBody CurrencyDtos.CreateCustomCurrencyRequest request) {
        UnitMeshPrincipal principal = securityContextHelper.requireUserPrincipal();
        CurrencyDtos.CurrencyResponse created = currencyService.createCustomCurrency(principal, request);
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.ok(created));
    }

    @PatchMapping("/{id}")
    public ResponseEntity<ApiResponse<CurrencyDtos.CurrencyResponse>> updateCustomCurrency(
            @PathVariable String id,
            @Valid @RequestBody CurrencyDtos.UpdateCustomCurrencyRequest request) {
        UnitMeshPrincipal principal = securityContextHelper.requireUserPrincipal();
        return ResponseEntity.ok(ApiResponse.ok(currencyService.updateCustomCurrency(principal, id, request)));
    }

    @GetMapping("/{code}/rate")
    public ResponseEntity<ApiResponse<CurrencyDtos.CurrencyRateResponse>> getRate(
            @PathVariable String code,
            @RequestParam(required = false) String target) {
        return ResponseEntity.ok(ApiResponse.ok(currencyService.getCurrentRate(code, target)));
    }

    @GetMapping("/{code}/rates/history")
    public ResponseEntity<ApiResponse<List<CurrencyDtos.RateHistoryItem>>> getRateHistory(
            @PathVariable String code) {
        return ResponseEntity.ok(ApiResponse.ok(currencyService.getRateHistory(code)));
    }
}
