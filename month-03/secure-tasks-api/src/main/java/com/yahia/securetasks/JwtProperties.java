package com.yahia.securetasks;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * External JWT configuration. {@code signingKey} is the Base64 encoding of at least
 * 32 random bytes, supplied through the JWT_SIGNING_KEY environment variable or .env.
 */
@ConfigurationProperties("security.jwt")
public record JwtProperties(String signingKey) {

    @Override
    public String toString() {
        return "JwtProperties[signingKey=<redacted>]";
    }
}
