package com.yahia.securetasks;

import com.nimbusds.jose.jwk.source.ImmutableSecret;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;

/**
 * Token issuing only. No JwtDecoder bean is defined, so incoming bearer tokens are not
 * authenticated yet (Phase 3). The encoder bean is created eagerly, so the application
 * fails at startup when the signing key is missing, malformed or too short.
 */
@Configuration
@EnableConfigurationProperties(JwtProperties.class)
public class JwtConfig {

    @Bean
    JwtEncoder jwtEncoder(JwtProperties properties) {
        return new NimbusJwtEncoder(new ImmutableSecret<>(JwtSigningKey.fromBase64(properties.signingKey())));
    }
}
