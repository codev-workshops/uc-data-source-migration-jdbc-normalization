package com.workshop.loanservice.migration.admin;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.security.MessageDigest;
import java.security.SecureRandom;
import java.nio.charset.StandardCharsets;
import java.util.HexFormat;

/** A3: one random token per server start, printed once in the log; every admin POST must carry it. */
public class AdminToken {

    private static final Logger log = LoggerFactory.getLogger(AdminToken.class);
    private final String value;

    public AdminToken() {
        byte[] bytes = new byte[16];
        new SecureRandom().nextBytes(bytes);
        value = HexFormat.of().formatHex(bytes);
        log.warn("Migration admin token (needed on the admin page): {}", value);
    }

    public boolean matches(String candidate) {
        return candidate != null && MessageDigest.isEqual(value.getBytes(StandardCharsets.UTF_8),
                candidate.getBytes(StandardCharsets.UTF_8));
    }

    public String value() {
        return value;
    }
}
