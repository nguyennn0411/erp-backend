package com.company.erp.shared.security;

import java.io.Serial;
import java.io.Serializable;
import java.security.Principal;
import java.util.UUID;

/**
 * Principal stored in the server-side session (Redis). Contains no secrets. {@link #getName()} returns
 * the user id so Spring Session can index sessions per user for revocation.
 */
public record AuthenticatedUser(
        UUID id,
        String email,
        String fullName,
        boolean superAdmin,
        boolean mfaEnabled,
        boolean mustChangePassword) implements Principal, Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    @Override
    public String getName() {
        return id.toString();
    }

    public AuthenticatedUser withMfaEnabled(boolean enabled) {
        return new AuthenticatedUser(id, email, fullName, superAdmin, enabled, mustChangePassword);
    }

    public AuthenticatedUser withMustChangePassword(boolean value) {
        return new AuthenticatedUser(id, email, fullName, superAdmin, mfaEnabled, value);
    }

    public AuthenticatedUser withFullName(String name) {
        return new AuthenticatedUser(id, email, name, superAdmin, mfaEnabled, mustChangePassword);
    }
}
