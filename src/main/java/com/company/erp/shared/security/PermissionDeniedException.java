package com.company.erp.shared.security;

import java.util.Map;

import org.springframework.http.HttpStatus;

import com.company.erp.shared.exceptions.ErpException;

public class PermissionDeniedException extends ErpException {

    public PermissionDeniedException(String permission) {
        super(HttpStatus.FORBIDDEN, "PERMISSION_DENIED", "Missing permission " + permission,
                Map.of("permission", permission));
    }
}
