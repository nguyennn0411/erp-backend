package com.company.erp.modules.identity.application;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.company.erp.modules.identity.UserDirectory;
import com.company.erp.modules.identity.domain.UserAccount;
import com.company.erp.modules.identity.repository.UserAccountRepository;
import com.company.erp.shared.auditing.AuditPublisher;
import com.company.erp.shared.exceptions.ErpException;

@Service
class UserDirectoryService implements UserDirectory {

    private final UserAccountRepository users;
    private final PasswordEncoder passwordEncoder;
    private final AuditPublisher audit;

    UserDirectoryService(UserAccountRepository users, PasswordEncoder passwordEncoder, AuditPublisher audit) {
        this.users = users;
        this.passwordEncoder = passwordEncoder;
        this.audit = audit;
    }

    static UserSummary toSummary(UserAccount u) {
        return new UserSummary(u.getId(), u.getEmail(), u.getFullName(), u.getStatus().name(), u.isMfaEnabled(),
                u.isSuperAdmin());
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<UserSummary> findById(UUID id) {
        return users.findById(id).map(UserDirectoryService::toSummary);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<UserSummary> findByEmail(String email) {
        return users.findByEmail(UserAccount.normalizeEmail(email)).map(UserDirectoryService::toSummary);
    }

    @Override
    @Transactional(readOnly = true)
    public List<UserSummary> findAllByIds(Collection<UUID> ids) {
        return users.findAllById(ids).stream().map(UserDirectoryService::toSummary).toList();
    }

    @Override
    @Transactional
    public UserSummary createUser(NewUserCommand command) {
        String email = UserAccount.normalizeEmail(command.email());
        if (users.findByEmail(email).isPresent()) {
            throw ErpException.conflict("EMAIL_ALREADY_EXISTS", "A user with this email already exists");
        }
        PasswordPolicy.validate(command.initialPassword(), email);
        UserAccount user = new UserAccount(email, command.fullName(), passwordEncoder.encode(command.initialPassword()));
        user.changePassword(user.getPasswordHash(), true);
        users.save(user);
        audit.record("user.created", "user", user.getId(), "Created user account " + email, Map.of("email", email));
        return toSummary(user);
    }
}
