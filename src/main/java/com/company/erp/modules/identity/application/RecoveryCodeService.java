package com.company.erp.modules.identity.application;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.company.erp.modules.identity.domain.RecoveryCode;
import com.company.erp.modules.identity.repository.RecoveryCodeRepository;

/** Generates and consumes single-use MFA recovery codes (format XXXXX-XXXXX, ~50 bits entropy). */
@Service
public class RecoveryCodeService {

    private static final String ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
    static final int COUNT = 10;

    private final RecoveryCodeRepository repository;
    private final SecureRandom random = new SecureRandom();

    public RecoveryCodeService(RecoveryCodeRepository repository) {
        this.repository = repository;
    }

    /** Replaces all codes of the user; returns the plaintext codes (shown once). */
    @Transactional
    public List<String> regenerate(UUID userId) {
        repository.deleteAllForUser(userId);
        List<String> codes = new ArrayList<>(COUNT);
        for (int i = 0; i < COUNT; i++) {
            String code = randomChunk() + "-" + randomChunk();
            codes.add(code);
            repository.save(new RecoveryCode(userId, hash(code)));
        }
        return codes;
    }

    @Transactional
    public boolean consume(UUID userId, String rawCode) {
        String normalized = rawCode.trim().toUpperCase(Locale.ROOT);
        String hashed = hash(normalized);
        for (RecoveryCode rc : repository.findByUserIdAndUsedAtIsNull(userId)) {
            if (MessageDigest.isEqual(rc.getCodeHash().getBytes(StandardCharsets.US_ASCII),
                    hashed.getBytes(StandardCharsets.US_ASCII))) {
                rc.markUsed();
                return true;
            }
        }
        return false;
    }

    public long remaining(UUID userId) {
        return repository.countByUserIdAndUsedAtIsNull(userId);
    }

    @Transactional
    public void deleteAll(UUID userId) {
        repository.deleteAllForUser(userId);
    }

    private String randomChunk() {
        StringBuilder sb = new StringBuilder(5);
        for (int i = 0; i < 5; i++) {
            sb.append(ALPHABET.charAt(random.nextInt(ALPHABET.length())));
        }
        return sb.toString();
    }

    static String hash(String code) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(code.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
