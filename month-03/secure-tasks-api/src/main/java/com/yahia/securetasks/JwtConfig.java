package com.yahia.securetasks;

import com.nimbusds.jose.jwk.source.ImmutableSecret;
import java.time.Clock;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwtClaimNames;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter;

/**
 * Token issuing and token validation share one HS256 key. Both beans are created eagerly, so
 * the application fails at startup when the signing key is missing, malformed or too short.
 */
@Configuration
@EnableConfigurationProperties(JwtProperties.class)
public class JwtConfig {

    @Bean
    JwtEncoder jwtEncoder(JwtProperties properties) {
        return new NimbusJwtEncoder(new ImmutableSecret<>(JwtSigningKey.fromBase64(properties.signingKey())));
    }

    /**
     * Verifies the HMAC signature with the configured key, accepts HS256 only (any other "alg",
     * including "none", RS256, HS384 and HS512, is rejected before signature verification),
     * then applies the claim rules in {@link AccessTokenValidation}.
     */
    @Bean
    JwtDecoder jwtDecoder(JwtProperties properties) {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withSecretKey(JwtSigningKey.fromBase64(properties.signingKey()))
                .macAlgorithm(MacAlgorithm.HS256)
                .build();
        decoder.setJwtValidator(AccessTokenValidation.validator(Clock.systemUTC()));
        return decoder;
    }

    /**
     * Maps a validated token to a JwtAuthenticationToken: the "sub" claim (database user ID) is
     * the authentication name, and the "role" claim becomes the single authority ROLE_USER or
     * ROLE_ADMIN. The default "scope"/"scp" mapping to SCOPE_ authorities is replaced entirely.
     */
    static JwtAuthenticationConverter jwtAuthenticationConverter() {
        JwtGrantedAuthoritiesConverter authorities = new JwtGrantedAuthoritiesConverter();
        authorities.setAuthoritiesClaimName(JwtTokenService.ROLE_CLAIM);
        authorities.setAuthorityPrefix("ROLE_");
        JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(authorities);
        converter.setPrincipalClaimName(JwtClaimNames.SUB);
        return converter;
    }
}
