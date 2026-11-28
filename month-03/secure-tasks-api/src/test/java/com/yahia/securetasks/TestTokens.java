package com.yahia.securetasks;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.Signature;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * Builds arbitrary signed tokens for negative tests, independently of the application's
 * encoder. Claims are raw JSON, so wrong types, nulls and missing claims can be expressed.
 * Signing uses javax.crypto and java.security directly; this is test tooling only.
 */
final class TestTokens {

    static final String HS256_HEADER = "{\"alg\":\"HS256\",\"typ\":\"JWT\"}";
    static final byte[] TEST_KEY = Base64.getDecoder().decode(TestJwtKeys.SIGNING_KEY_BASE64);
    static final byte[] OTHER_KEY = "a-different-synthetic-test-key-0".getBytes(StandardCharsets.US_ASCII);

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private TestTokens() {
    }

    /** Claims equivalent to a freshly issued token: iat now, exp 10 minutes later. */
    static ObjectNode validClaims(long userId, String role) {
        long now = Instant.now().getEpochSecond();
        ObjectNode claims = MAPPER.createObjectNode();
        claims.put("iss", JwtTokenService.ISSUER);
        claims.putArray("aud").add(JwtTokenService.AUDIENCE);
        claims.put("sub", Long.toString(userId));
        claims.put("iat", now);
        claims.put("exp", now + 600);
        claims.put("role", role);
        return claims;
    }

    /** Replaces (or adds) one claim with a raw JSON value, for example "\"abc\"", "42" or "null". */
    static ObjectNode withRawClaim(ObjectNode claims, String name, String rawJson) {
        try {
            JsonNode value = MAPPER.readTree(rawJson);
            claims.set(name, value);
            return claims;
        } catch (Exception e) {
            throw new IllegalArgumentException("Not valid JSON: " + rawJson, e);
        }
    }

    static String hs256(JsonNode claims) {
        return hmac(HS256_HEADER, claims.toString(), "HmacSHA256", TEST_KEY);
    }

    /** Signs exactly the given header and payload text with an HMAC algorithm and key. */
    static String hmac(String headerJson, String payloadJson, String macAlgorithm, byte[] key) {
        String signingInput = encode(headerJson) + "." + encode(payloadJson);
        try {
            Mac mac = Mac.getInstance(macAlgorithm);
            mac.init(new SecretKeySpec(key, macAlgorithm));
            return signingInput + "." + encode(mac.doFinal(signingInput.getBytes(StandardCharsets.US_ASCII)));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    /** A correctly formed RS256 token, signed with a fresh RSA key the application has never seen. */
    static String rs256(JsonNode claims) {
        String signingInput = encode("{\"alg\":\"RS256\",\"typ\":\"JWT\"}") + "." + encode(claims.toString());
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(2048);
            KeyPair keyPair = generator.generateKeyPair();
            Signature signature = Signature.getInstance("SHA256withRSA");
            signature.initSign(keyPair.getPrivate());
            signature.update(signingInput.getBytes(StandardCharsets.US_ASCII));
            return signingInput + "." + encode(signature.sign());
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    static String unsigned(JsonNode claims) {
        return encode("{\"alg\":\"none\",\"typ\":\"JWT\"}") + "." + encode(claims.toString()) + ".";
    }

    static List<String> segments(String token) {
        return List.of(token.split("\\.", -1));
    }

    static String encode(String text) {
        return encode(text.getBytes(StandardCharsets.UTF_8));
    }

    static String encode(byte[] bytes) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }
}
