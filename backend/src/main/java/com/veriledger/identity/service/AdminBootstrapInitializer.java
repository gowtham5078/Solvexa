package com.veriledger.identity.service;

import com.veriledger.audit.service.AuditService;
import com.veriledger.identity.entity.Role;
import com.veriledger.identity.entity.User;
import com.veriledger.identity.repository.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Map;

@Component
public class AdminBootstrapInitializer implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(AdminBootstrapInitializer.class);

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final AuditService auditService;
    private final String bootstrapEmail;
    private final String bootstrapPassword;
    private final String bootstrapName;

    public AdminBootstrapInitializer(
            UserRepository userRepository,
            PasswordEncoder passwordEncoder,
            AuditService auditService,
            @Value("${app.bootstrap.admin-email:}") String bootstrapEmail,
            @Value("${app.bootstrap.admin-password:}") String bootstrapPassword,
            @Value("${app.bootstrap.admin-name:Platform Administrator}") String bootstrapName) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.auditService = auditService;
        this.bootstrapEmail = bootstrapEmail;
        this.bootstrapPassword = bootstrapPassword;
        this.bootstrapName = bootstrapName;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        if (bootstrapEmail == null || bootstrapEmail.isBlank()
                || bootstrapPassword == null || bootstrapPassword.isBlank()) {
            return;
        }
        if (userRepository.countByRole(Role.ADMIN) > 0) {
            return;
        }
        String normalizedEmail = bootstrapEmail.trim().toLowerCase(Locale.ROOT);
        if (userRepository.existsByEmailIgnoreCase(normalizedEmail)) {
            log.warn("Admin bootstrap skipped: email already exists");
            return;
        }
        if (bootstrapPassword.length() < 8 || bootstrapPassword.getBytes(StandardCharsets.UTF_8).length > 72) {
            throw new IllegalStateException("BOOTSTRAP_ADMIN_PASSWORD must be 8..72 bytes when configured");
        }

        User admin = new User(
                bootstrapName == null || bootstrapName.isBlank() ? "Platform Administrator" : bootstrapName.trim(),
                normalizedEmail,
                passwordEncoder.encode(bootstrapPassword),
                Role.ADMIN,
                true,
                false,
                null
        );
        User saved = userRepository.save(admin);
        auditService.recordEvent(
                saved.getId(),
                "ADMIN_BOOTSTRAPPED",
                "USER",
                saved.getId(),
                "bootstrap-" + saved.getId(),
                Map.of("role", Role.ADMIN.name())
        );
        log.info("Bootstrapped initial ADMIN user id={}", saved.getId());
    }
}
