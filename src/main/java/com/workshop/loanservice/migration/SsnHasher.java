package com.workshop.loanservice.migration;

import com.workshop.loanservice.config.AppProperties;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.HexFormat;

/**
 * Re-hashes BORR_SSN_ENCR into borrowers.ssn_hash with a keyed HMAC-SHA256 so the modern table never
 * stores the legacy reversible value. The key comes from {@code app.migration.ssn-hash-key}.
 */
@Component
public class SsnHasher {

    public static final String PREFIX = "hmac-sha256:";
    private static final String ALGORITHM = "HmacSHA256";

    private final SecretKeySpec key;

    public SsnHasher(AppProperties properties) {
        String secret = properties.getMigration().getSsnHashKey();
        if (secret == null || secret.isBlank()) {
            throw new IllegalStateException("app.migration.ssn-hash-key must not be blank");
        }
        this.key = new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), ALGORITHM);
    }

    public String hash(String value) {
        try {
            Mac mac = Mac.getInstance(ALGORITHM);
            mac.init(key);
            return PREFIX + HexFormat.of().formatHex(mac.doFinal(value.trim().getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("HMAC-SHA256 unavailable", e);
        }
    }
}
