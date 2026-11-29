package com.company.erp.modules.identity.application;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.company.erp.modules.identity.domain.UserAccount;
import com.company.erp.modules.identity.repository.UserAccountRepository;
import com.company.erp.shared.config.ErpProperties;

/**
 * Minimal bootstrap data: creates the first super admin from environment variables
 * ({@code ERP_BOOTSTRAP_ADMIN_EMAIL}/{@code ERP_BOOTSTRAP_ADMIN_PASSWORD}) when no super admin exists.
 * No credentials are stored in migrations or source code. The admin must change the password on first login.
 */
@Component
class BootstrapAdminInitializer implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(BootstrapAdminInitializer.class);

    private final UserAccountRepository users;
    private final PasswordEncoder passwordEncoder;
    private final ErpProperties properties;

    BootstrapAdminInitializer(UserAccountRepository users, PasswordEncoder passwordEncoder, ErpProperties properties) {
        this.users = users;
        this.passwordEncoder = passwordEncoder;
        this.properties = properties;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        if (users.existsBySuperAdminTrue()) {
            return;
        }
        ErpProperties.Bootstrap b = properties.bootstrap();
        if (b == null || b.adminEmail() == null || b.adminEmail().isBlank() || b.adminPassword() == null
                || b.adminPassword().isBlank()) {
            log.warn("No super admin exists and ERP_BOOTSTRAP_ADMIN_EMAIL/PASSWORD are not set; skipping bootstrap");
            return;
        }
        PasswordPolicy.validate(b.adminPassword(), b.adminEmail());
        UserAccount admin = users.findByEmail(UserAccount.normalizeEmail(b.adminEmail()))
                .orElseGet(() -> new UserAccount(b.adminEmail(), b.adminName(), passwordEncoder.encode(b.adminPassword())));
        admin.grantSuperAdmin();
        admin.changePassword(admin.getPasswordHash(), true);
        users.save(admin);
        log.info("Bootstrap super admin created (must change password on first login)");
    }
}
