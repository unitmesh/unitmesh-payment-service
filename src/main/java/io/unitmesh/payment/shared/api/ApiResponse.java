package io.unitmesh.payment.shared.api;

import org.springframework.data.domain.Page;

import java.util.List;
import java.util.Map;

public record ApiResponse<T>(
        boolean success,
        T data,
        ApiMeta meta,
        ApiError error
) {
    public static <T> ApiResponse<T> ok(T data) {
        return new ApiResponse<>(true, data, ApiMeta.now(), null);
    }

    public static <T> ApiResponse<List<T>> paged(Page<T> page) {
        return new ApiResponse<>(true, page.getContent(), ApiMeta.fromPage(page), null);
    }

    public static <T> ApiResponse<T> error(String code, String message, Map<String, Object> details) {
        return new ApiResponse<>(false, null, ApiMeta.now(), new ApiError(code, message, details));
    }

    public static <T> ApiResponse<T> error(String code, String message) {
        return new ApiResponse<>(false, null, ApiMeta.now(), new ApiError(code, message, null));
    }
}
