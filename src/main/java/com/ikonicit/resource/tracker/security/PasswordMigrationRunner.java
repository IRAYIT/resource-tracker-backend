package com.ikonicit.resource.tracker.security;

import com.ikonicit.resource.tracker.entity.Credentials;
import com.ikonicit.resource.tracker.repository.CredentialsRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

@Component
public class PasswordMigrationRunner implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(PasswordMigrationRunner.class);

    private final CredentialsRepository credentialsRepository;
    private final PasswordEncoder passwordEncoder;

    public PasswordMigrationRunner(CredentialsRepository credentialsRepository,
                                   PasswordEncoder passwordEncoder) {
        this.credentialsRepository = credentialsRepository;
        this.passwordEncoder = passwordEncoder;
    }

    @Override
    public void run(ApplicationArguments args) {
        List<Credentials> changed = new ArrayList<>();
        for (Credentials c : credentialsRepository.findAll()) {
            String p = c.getPassword();
            if (p == null || p.isBlank()) {
                continue;
            }
            boolean hashed = p.startsWith("$2a$") || p.startsWith("$2b$") || p.startsWith("$2y$");
            if (!hashed) {
                c.setPassword(passwordEncoder.encode(p));
                changed.add(c);
            }
        }
        if (!changed.isEmpty()) {
            credentialsRepository.saveAll(changed);
            log.warn("Security migration: {} plaintext password(s) were converted to BCrypt", changed.size());
        }
    }
}