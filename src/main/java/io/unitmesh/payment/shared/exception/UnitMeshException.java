package io.unitmesh.payment.shared.exception;

import org.springframework.http.HttpStatus;

import java.util.Map;

public class UnitMeshException extends RuntimeException {
    private final ErrorCode errorCode;
    private final HttpStatus httpStatus;
    private final Map<String, Object> details;

    public UnitMeshException(ErrorCode errorCode, String message) {
        this(errorCode, errorCode.getStatus(), message, null);
    }

    public UnitMeshException(ErrorCode errorCode, String message, Map<String, Object> details) {
        this(errorCode, errorCode.getStatus(), message, details);
    }

    public UnitMeshException(ErrorCode errorCode, HttpStatus httpStatus, String message, Map<String, Object> details) {
        super(message);
        this.errorCode = errorCode;
        this.httpStatus = httpStatus;
        this.details = details;
    }

    public ErrorCode getErrorCode() {
        return errorCode;
    }

    public HttpStatus getHttpStatus() {
        return httpStatus;
    }

    public Map<String, Object> getDetails() {
        return details;
    }
}
