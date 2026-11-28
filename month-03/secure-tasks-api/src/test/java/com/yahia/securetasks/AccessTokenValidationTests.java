package com.yahia.securetasks;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.node.ObjectNode;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;

/**
 * Boundary tests with a fixed clock. The decoder is configured exactly like the application's
 * (same key type, HS256 only, same validator), so real signed tokens go through Nimbus parsing,
 * claim conversion and validation.
 */
class AccessTokenValidationTests {

    private static final long NOW = 1_800_000_000L;

    private final NimbusJwtDecoder decoder = decoderAt(NOW);

    @Test
    void tokenIsRejectedAtTheExpiryInstantAndOneSecondAfter() {
        assertAccepted(claims().put("iat", NOW - 10).put("exp", NOW + 1));
        assertRejected(claims().put("iat", NOW - 10).put("exp", NOW));
        assertRejected(claims().put("iat", NOW - 10).put("exp", NOW - 1));
    }

    @Test
    void issuedAtMayBeNowButNotInTheFuture() {
        assertAccepted(claims().put("iat", NOW).put("exp", NOW + 900));
        assertRejected(claims().put("iat", NOW + 1).put("exp", NOW + 900));
    }

    @Test
    void notBeforeIsHonouredToTheSecond() {
        assertAccepted(claims().put("iat", NOW - 10).put("nbf", NOW));
        assertRejected(claims().put("iat", NOW - 10).put("nbf", NOW + 1));
    }

    @Test
    void lifetimeMayNotExceedTheIssuedLifetime() {
        assertAccepted(claims().put("iat", NOW - 1).put("exp", NOW - 1 + 900));
        assertRejected(claims().put("iat", NOW - 1).put("exp", NOW - 1 + 901));
    }

    @Test
    void validatorAcceptsTokensIssuedLongBeforeNowWithinTheirLifetime() {
        // Guards against JwtIssuedAtValidator semantics, which with zero skew reject iat < now.
        assertAccepted(claims().put("iat", NOW - 899).put("exp", NOW + 1));
    }

    @Test
    void subjectMustBeACanonicalPositiveDatabaseId() {
        for (Object valid : List.of("1", "42", "9223372036854775807")) {
            assertThat(AccessTokenValidation.isDatabaseUserId(valid)).as("%s", valid).isTrue();
        }
        for (Object invalid : java.util.Arrays.asList(
                null, 42, 42L, List.of("1"), "", "0", "-1", "+1", "01", " 1", "1 ", "1.0", "1e3", "0x1",
                "9223372036854775808", "99999999999999999999", "١")) {
            assertThat(AccessTokenValidation.isDatabaseUserId(invalid)).as("%s", invalid).isFalse();
        }
    }

    @Test
    void roleMustBeExactlyOneKnownName() {
        assertThat(AccessTokenValidation.isRecognizedRole("USER")).isTrue();
        assertThat(AccessTokenValidation.isRecognizedRole("ADMIN")).isTrue();
        for (Object invalid : java.util.Arrays.asList(
                null, Role.USER, "user", "Admin", "ROLE_USER", "", " USER", "USER ADMIN", List.of("USER"), 1)) {
            assertThat(AccessTokenValidation.isRecognizedRole(invalid)).as("%s", invalid).isFalse();
        }
    }

    @Test
    void numericSubjectIsRejectedAlthoughNimbusConvertsItToAString() {
        assertRejected(TestTokens.withRawClaim(claims(), "sub", "42"));
        assertAccepted(TestTokens.withRawClaim(claims(), "sub", "\"42\""));
    }

    /** Spring's thumbprint validator threw for several of these; now every value is a clean rejection. */
    @Test
    void confirmationClaimIsRejectedWhateverItsValue() {
        for (String raw : List.of("null", "\"x\"", "5", "true", "[]", "{}", "{\"x5t#S256\":5}",
                "{\"x5t#S256\":\"abc\"}", "{\"jkt\":5}", "{\"jkt\":\"abc\"}")) {
            assertRejected(TestTokens.withRawClaim(claims(), "cnf", raw));
        }
    }

    private static ObjectNode claims() {
        ObjectNode claims = TestTokens.validClaims(42, "USER");
        claims.put("iat", NOW - 10);
        claims.put("exp", NOW + 600);
        return claims;
    }

    private void assertAccepted(ObjectNode claims) {
        assertThat(decoder.decode(TestTokens.hs256(claims)).getSubject()).isEqualTo(claims.get("sub").asText());
    }

    private void assertRejected(ObjectNode claims) {
        assertThatThrownBy(() -> decoder.decode(TestTokens.hs256(claims))).isInstanceOf(BadJwtException.class);
    }

    private static NimbusJwtDecoder decoderAt(long epochSecond) {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withSecretKey(TestJwtKeys.signingKey())
                .macAlgorithm(MacAlgorithm.HS256)
                .build();
        decoder.setJwtValidator(AccessTokenValidation.validator(
                Clock.fixed(Instant.ofEpochSecond(epochSecond), ZoneOffset.UTC)));
        return decoder;
    }
}
