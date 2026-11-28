package com.yahia.securetasks;

import com.nimbusds.jose.JOSEObject;
import java.text.ParseException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2ErrorCodes;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtAudienceValidator;
import org.springframework.security.oauth2.jwt.JwtClaimNames;
import org.springframework.security.oauth2.jwt.JwtClaimValidator;
import org.springframework.security.oauth2.jwt.JwtIssuerValidator;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;

/**
 * Claim rules for incoming access tokens. NimbusJwtDecoder checks the signature and the HS256
 * algorithm first, so these rules only ever see tokens signed with the application's key.
 *
 * <p>Validators must never throw: an exception escaping validation is not converted into a
 * rejected token and would surface as HTTP 500. Every predicate therefore checks types with
 * {@code instanceof} instead of casting, and error descriptions never include claim values.
 */
final class AccessTokenValidation {

    /** Single server, single clock: no tolerance for expired or not-yet-valid tokens. */
    static final Duration CLOCK_SKEW = Duration.ZERO;

    /** A positive BIGINT in canonical form: no sign, no leading zeros, no whitespace. */
    private static final Pattern DATABASE_ID = Pattern.compile("[1-9][0-9]{0,18}");

    private AccessTokenValidation() {
    }

    static OAuth2TokenValidator<Jwt> validator(Clock clock) {
        // Checks exp and nbf when present. Its presence is enforced separately below.
        JwtTimestampValidator expiryAndNotBefore = new JwtTimestampValidator(CLOCK_SKEW);
        expiryAndNotBefore.setClock(clock);

        // Composed directly rather than with JwtValidators.createDefaultWithValidators, which adds
        // X509CertificateThumbprintValidator. That validator casts the "cnf" claim without
        // checking its type and throws (HTTP 500) for values such as "x" or {"x5t#S256":5}.
        // This application never issues "cnf", so RawPayloadValidator rejects it outright.
        // JwtIssuedAtValidator is deliberately not used: it also rejects tokens issued more than
        // clockSkew ago, so with zero skew it would reject every token after its first second.
        return new DelegatingOAuth2TokenValidator<>(List.of(
                expiryAndNotBefore,
                new JwtIssuerValidator(JwtTokenService.ISSUER),
                new JwtAudienceValidator(JwtTokenService.AUDIENCE),
                new JwtClaimValidator<Object>(JwtClaimNames.EXP, Instant.class::isInstance),
                new JwtClaimValidator<Object>(JwtClaimNames.IAT, Instant.class::isInstance),
                new JwtClaimValidator<Object>(JwtClaimNames.SUB, AccessTokenValidation::isDatabaseUserId),
                new RawPayloadValidator(),
                new JwtClaimValidator<Object>(JwtTokenService.ROLE_CLAIM, AccessTokenValidation::isRecognizedRole),
                new TimestampConsistencyValidator(clock)));
    }

    static boolean isDatabaseUserId(Object subject) {
        if (!(subject instanceof String value) || !DATABASE_ID.matcher(value).matches()) {
            return false;
        }
        try {
            return Long.parseLong(value) > 0;
        } catch (NumberFormatException tooLarge) {
            return false;
        }
    }

    /** Exactly one role name, case-sensitive. Rejects arrays, numbers and space-separated lists. */
    static boolean isRecognizedRole(Object role) {
        if (!(role instanceof String value)) {
            return false;
        }
        for (Role candidate : Role.values()) {
            if (candidate.name().equals(value)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Rules that need the payload exactly as sent, which Nimbus reads again here from the
     * already verified token:
     * <ul>
     *   <li>"sub" must be a JSON string (RFC 7519). Nimbus turns a numeric subject such as 42
     *       into "42" while parsing, so the claims map cannot tell the two apart.</li>
     *   <li>"cnf" (proof-of-possession confirmation, RFC 7800) must be absent, with any value,
     *       including null. This application never issues it, and Spring Security's DPoP and
     *       certificate-binding code casts it without type checks.</li>
     * </ul>
     */
    static final class RawPayloadValidator implements OAuth2TokenValidator<Jwt> {

        private static final String CONFIRMATION_CLAIM = "cnf";

        @Override
        public OAuth2TokenValidatorResult validate(Jwt jwt) {
            Map<String, Object> payload;
            try {
                payload = JOSEObject.parse(jwt.getTokenValue()).getPayload().toJSONObject();
            } catch (ParseException | RuntimeException unreadable) {
                // Not reachable for a token Nimbus has just verified; reject rather than throw.
                return failure("The token payload could not be read");
            }
            if (payload == null) {
                return failure("The token payload could not be read");
            }
            List<OAuth2Error> errors = new ArrayList<>();
            if (!(payload.get(JwtClaimNames.SUB) instanceof String)) {
                errors.add(invalid("The sub claim must be a JSON string"));
            }
            if (payload.containsKey(CONFIRMATION_CLAIM)) {
                errors.add(invalid("The cnf claim is not supported"));
            }
            return errors.isEmpty() ? OAuth2TokenValidatorResult.success() : OAuth2TokenValidatorResult.failure(errors);
        }

        private static OAuth2TokenValidatorResult failure(String description) {
            return OAuth2TokenValidatorResult.failure(invalid(description));
        }
    }

    private static OAuth2Error invalid(String description) {
        return new OAuth2Error(OAuth2ErrorCodes.INVALID_TOKEN, description, null);
    }

    /**
     * Rules the standard validators do not cover: iat must not be in the future, the token
     * must expire after it was issued and within the issuer's access-token lifetime, nbf (if
     * present) must fall inside [iat, exp), and the token is rejected at the expiry instant
     * itself (JwtTimestampValidator still accepts it when now equals exp).
     */
    static final class TimestampConsistencyValidator implements OAuth2TokenValidator<Jwt> {

        private final Clock clock;

        TimestampConsistencyValidator(Clock clock) {
            this.clock = clock;
        }

        @Override
        public OAuth2TokenValidatorResult validate(Jwt jwt) {
            Map<String, Object> claims = jwt.getClaims();
            // Missing or mistyped timestamps are reported by the presence validators.
            if (!(claims.get(JwtClaimNames.IAT) instanceof Instant issuedAt)
                    || !(claims.get(JwtClaimNames.EXP) instanceof Instant expiresAt)) {
                return OAuth2TokenValidatorResult.success();
            }
            Instant now = Instant.now(clock);
            List<OAuth2Error> errors = new ArrayList<>();
            if (issuedAt.isAfter(now)) {
                errors.add(invalid("The iat claim is in the future"));
            }
            if (!expiresAt.isAfter(issuedAt)) {
                errors.add(invalid("The exp claim is not after the iat claim"));
            } else if (Duration.between(issuedAt, expiresAt).compareTo(JwtTokenService.ACCESS_TOKEN_LIFETIME) > 0) {
                errors.add(invalid("The token lifetime exceeds the access token lifetime"));
            }
            if (!now.isBefore(expiresAt)) {
                errors.add(invalid("The token has expired"));
            }
            Object notBefore = claims.get(JwtClaimNames.NBF);
            if (notBefore != null && !(notBefore instanceof Instant nbf
                    && !nbf.isBefore(issuedAt) && nbf.isBefore(expiresAt))) {
                errors.add(invalid("The nbf claim is not between the iat and exp claims"));
            }
            return errors.isEmpty() ? OAuth2TokenValidatorResult.success() : OAuth2TokenValidatorResult.failure(errors);
        }
    }
}
