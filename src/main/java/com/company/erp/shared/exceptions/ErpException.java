package com.company.erp.shared.exceptions;

import java.util.Map;

import org.springframework.http.HttpStatus;

/**
 * Base business exception. {@code code} is a stable machine readable identifier the frontend maps
 * to localized messages; {@code message} is a developer oriented default (never contains secrets).
 */
public class ErpException extends RuntimeException {

    private final HttpStatus status;
    private final String code;
    private final transient Map<String, Object> details;

    public ErpException(HttpStatus status, String code, String message) {
        this(status, code, message, Map.of());
    }

    public ErpException(HttpStatus status, String code, String message, Map<String, Object> details) {
        super(message);
        this.status = status;
        this.code = code;
        this.details = details == null ? Map.of() : details;
    }

    public HttpStatus getStatus() {
        return status;
    }

    public String getCode() {
        return code;
    }

    public Map<String, Object> getDetails() {
        return details;
    }

    public static ErpException notFound(String resource) {
        return new ErpException(HttpStatus.NOT_FOUND, "NOT_FOUND", resource + " not found", Map.of("resource", resource));
    }

    public static ErpException conflict(String code, String message) {
        return new ErpException(HttpStatus.CONFLICT, code, message);
    }

    public static ErpException badRequest(String code, String message) {
        return new ErpException(HttpStatus.BAD_REQUEST, code, message);
    }

    public static ErpException forbidden(String code, String message) {
        return new ErpException(HttpStatus.FORBIDDEN, code, message);
    }

    public static ErpException unprocessable(String code, String message) {
        return new ErpException(HttpStatus.UNPROCESSABLE_CONTENT, code, message);
    }
}
