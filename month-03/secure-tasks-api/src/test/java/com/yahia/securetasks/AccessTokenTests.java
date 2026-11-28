package com.yahia.securetasks;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nimbusds.jose.jwk.source.ImmutableSecret;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.test.web.servlet.MockMvc;

/** Verifies issued tokens with test-side tools only: the test key, a separate decoder, raw HMAC. */
@SpringBootTest
@AutoConfigureMockMvc
class AccessTokenTests {

    private static final String DEMO_PASSWORD = "demo-token-password-not-real-1";
    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private RegistrationService registrationService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private Long aliceId;

    @BeforeEach
    void registerAlice() {
        userRepository.deleteAll();
        aliceId = registrationService.register(new RegistrationRequest("alice", DEMO_PASSWORD)).id();
    }

    @Test
    void tokenUsesHs256AndCarriesExactlyTheExpectedClaims() throws Exception {
        Instant before = Instant.now().minusSeconds(1);
        String token = loginAndGetToken();
        Instant after = Instant.now();

        JsonNode header = TestJwtKeys.decodeSegment(token, 0);
        assertThat(header.get("alg").asText()).isEqualTo("HS256");
        assertThat(header.get("typ").asText()).isEqualTo("JWT");

        Jwt jwt = TestJwtKeys.independentDecoder().decode(token);
        assertThat(jwt.getHeaders()).containsEntry("alg", "HS256");
        assertThat(jwt.getClaims().keySet()).containsExactlyInAnyOrder("iss", "aud", "sub", "iat", "exp", "role");
        assertThat(jwt.getSubject()).isEqualTo(aliceId.toString());
        assertThat(jwt.getClaimAsString("iss")).isEqualTo("secure-tasks-api");
        assertThat(jwt.getAudience()).containsExactly("secure-tasks-api");
        assertThat(jwt.getClaimAsString("role")).isEqualTo("USER");
        assertThat(jwt.getIssuedAt()).isBetween(before, after);
    }

    @Test
    void tokenExpiresExactly15MinutesAfterIssue() throws Exception {
        Jwt jwt = TestJwtKeys.independentDecoder().decode(loginAndGetToken());

        assertThat(Duration.between(jwt.getIssuedAt(), jwt.getExpiresAt())).isEqualTo(Duration.ofMinutes(15));
    }

    @Test
    void signatureVerifiesWithRawHmacSha256() throws Exception {
        assertThat(TestJwtKeys.hasValidHs256Signature(loginAndGetToken())).isTrue();
    }

    @Test
    void roleClaimComesFromTheDatabaseAccount() throws Exception {
        jdbcTemplate.update("UPDATE users SET role = 'ADMIN' WHERE id = ?", aliceId);

        Jwt jwt = TestJwtKeys.independentDecoder().decode(loginAndGetToken());

        assertThat(jwt.getClaimAsString("role")).isEqualTo("ADMIN");
        assertThat(jwt.getSubject()).isEqualTo(aliceId.toString());
    }

    @Test
    void tamperedPayloadIsRejected() throws Exception {
        String[] parts = loginAndGetToken().split("\\.");
        String payload = new String(Base64.getUrlDecoder().decode(parts[1]));
        String elevated = payload.replace("\"role\":\"USER\"", "\"role\":\"ADMIN\"");
        assertThat(elevated).isNotEqualTo(payload);
        String forged = parts[0] + "." + TestJwtKeys.encodeSegment(elevated) + "." + parts[2];

        assertThat(TestJwtKeys.hasValidHs256Signature(forged)).isFalse();
        assertThatThrownBy(() -> TestJwtKeys.independentDecoder().decode(forged))
                .isInstanceOf(JwtException.class);
    }

    @Test
    void tamperedSignatureIsRejected() throws Exception {
        String[] parts = loginAndGetToken().split("\\.");
        // Change the first signature character: every bit of it is significant.
        char first = parts[2].charAt(0);
        String forged = parts[0] + "." + parts[1] + "." + (first == 'A' ? 'B' : 'A') + parts[2].substring(1);

        assertThatThrownBy(() -> TestJwtKeys.independentDecoder().decode(forged))
                .isInstanceOf(JwtException.class);
    }

    @Test
    void tokenSignedWithAnotherKeyIsRejected() throws Exception {
        Jwt genuine = TestJwtKeys.independentDecoder().decode(loginAndGetToken());
        byte[] otherKey = "a-different-synthetic-test-key-0".getBytes();
        NimbusJwtEncoder otherEncoder = new NimbusJwtEncoder(
                new ImmutableSecret<>(new SecretKeySpec(otherKey, "HmacSHA256")));
        JwtClaimsSet sameClaims = JwtClaimsSet.builder().claims(claims -> claims.putAll(genuine.getClaims())).build();
        String forged = otherEncoder.encode(JwtEncoderParameters.from(
                JwsHeader.with(MacAlgorithm.HS256).build(), sameClaims)).getTokenValue();

        assertThatThrownBy(() -> TestJwtKeys.independentDecoder().decode(forged))
                .isInstanceOf(JwtException.class);
    }

    @Test
    void unsignedTokenIsRejected() throws Exception {
        String[] parts = loginAndGetToken().split("\\.");
        String unsigned = TestJwtKeys.encodeSegment("{\"alg\":\"none\"}") + "." + parts[1] + ".";

        assertThatThrownBy(() -> TestJwtKeys.independentDecoder().decode(unsigned))
                .isInstanceOf(JwtException.class);
    }

    @Test
    void eachLoginIssuesAnIndependentlyValidToken() throws Exception {
        List<String> tokens = List.of(loginAndGetToken(), loginAndGetToken());

        for (String token : tokens) {
            assertThat(TestJwtKeys.independentDecoder().decode(token).getSubject()).isEqualTo(aliceId.toString());
        }
    }

    private String loginAndGetToken() throws Exception {
        String body = MAPPER.writeValueAsString(
                Map.of("username", "alice", "password", DEMO_PASSWORD));
        String response = mockMvc.perform(post("/auth/login").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return MAPPER.readTree(response).get("accessToken").asText();
    }
}
