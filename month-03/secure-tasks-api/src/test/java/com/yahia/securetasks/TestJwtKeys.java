package com.yahia.securetasks;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.List;
import javax.crypto.Mac;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwtClaimNames;
import org.springframework.security.oauth2.jwt.JwtClaimValidator;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;

/**
 * Test-side token verification, built from the test's own copy of the synthetic key and
 * never from application beans, so it checks the issued tokens independently.
 */
final class TestJwtKeys {

    /** Base64 of the 32 ASCII bytes "synthetic-test-only-hs256-key-00". Public and test-only. */
    static final String SIGNING_KEY_BASE64 = "c3ludGhldGljLXRlc3Qtb25seS1oczI1Ni1rZXktMDA=";

    private static final byte[] KEY_BYTES = Base64.getDecoder().decode(SIGNING_KEY_BASE64);
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private TestJwtKeys() {
    }

    static SecretKey signingKey() {
        return new SecretKeySpec(KEY_BYTES, "HmacSHA256");
    }

    /** Accepts only HS256 tokens signed with the test key, with valid iss, aud, iat and exp. */
    static NimbusJwtDecoder independentDecoder() {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withSecretKey(signingKey())
                .macAlgorithm(MacAlgorithm.HS256)
                .build();
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(
                JwtValidators.createDefaultWithIssuer("secure-tasks-api"),
                new JwtClaimValidator<List<String>>(JwtClaimNames.AUD,
                        audience -> audience != null && audience.contains("secure-tasks-api"))));
        return decoder;
    }

    /** Recomputes the HMAC-SHA256 signature with javax.crypto only, without any JWT library. */
    static boolean hasValidHs256Signature(String token) throws GeneralSecurityException {
        String[] parts = token.split("\\.");
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(signingKey());
        byte[] expected = mac.doFinal((parts[0] + "." + parts[1]).getBytes(StandardCharsets.US_ASCII));
        return MessageDigest.isEqual(expected, Base64.getUrlDecoder().decode(parts[2]));
    }

    static JsonNode decodeSegment(String token, int index) throws Exception {
        return MAPPER.readTree(Base64.getUrlDecoder().decode(token.split("\\.")[index]));
    }

    static String encodeSegment(String json) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(json.getBytes(StandardCharsets.UTF_8));
    }
}
