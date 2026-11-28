package com.yahia.securetasks;

import java.util.Base64;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;

/**
 * Turns the configured signing key into an HS256 key, or refuses to. Error messages never
 * include the configured value, and decoding errors are not chained because their messages
 * can quote characters of the input.
 */
final class JwtSigningKey {

    static final int MIN_KEY_BYTES = 32;

    private JwtSigningKey() {
    }

    static SecretKey fromBase64(String encoded) {
        if (encoded == null || encoded.isBlank()) {
            throw new IllegalStateException(
                    "JWT signing key is missing. Set JWT_SIGNING_KEY to the output of 'openssl rand -base64 32'.");
        }
        byte[] keyBytes;
        try {
            keyBytes = Base64.getDecoder().decode(encoded);
        } catch (IllegalArgumentException e) {
            throw new IllegalStateException(
                    "JWT signing key is not valid Base64. Generate one with 'openssl rand -base64 32'.");
        }
        if (keyBytes.length < MIN_KEY_BYTES) {
            throw new IllegalStateException("JWT signing key is too weak: HS256 requires at least "
                    + MIN_KEY_BYTES + " bytes (256 bits), but the configured key decodes to "
                    + keyBytes.length + " bytes.");
        }
        return new SecretKeySpec(keyBytes, "HmacSHA256");
    }
}
