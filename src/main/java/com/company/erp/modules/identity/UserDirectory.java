package com.company.erp.modules.identity;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Public API of the identity module for other modules. Exposes only non-sensitive user data;
 * password hashes and MFA secrets never leave the identity module.
 */
public interface UserDirectory {

    Optional<UserSummary> findById(UUID id);

    Optional<UserSummary> findByEmail(String email);

    List<UserSummary> findAllByIds(Collection<UUID> ids);

    /** Creates a user that must change the initial password on first login. */
    UserSummary createUser(NewUserCommand command);

    record UserSummary(UUID id, String email, String fullName, String status, boolean mfaEnabled, boolean superAdmin) {
    }

    record NewUserCommand(String email, String fullName, String initialPassword) {
    }
}
