package com.yahia.securetasks;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.aMapWithSize;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.security.web.context.RequestAttributeSecurityContextRepository;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

/**
 * Exercises the real bearer chain (BearerTokenAuthenticationFilter, JwtAuthenticationProvider,
 * NimbusJwtDecoder with the configured key and validators). No Spring Security test helper
 * such as jwt() or @WithMockUser is used: every token is a real signed string.
 *
 * <p>Crafted tokens use subject {@value #CRAFTED_USER_ID}, which has no database row. That a
 * valid crafted token is accepted for it is itself evidence that no account lookup happens.
 */
@SpringBootTest
@AutoConfigureMockMvc
class JwtAuthenticationTests {

    private static final String PASSWORD = "demo-bearer-password-not-real-1";
    private static final long CRAFTED_USER_ID = 4242;
    private static final String INVALID_TOKEN_CHALLENGE = "Bearer error=\"invalid_token\"";
    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private long aliceId;

    @BeforeEach
    void registerAlice() throws Exception {
        userRepository.deleteAll();
        aliceId = register("alice");
    }

    // ---- Valid tokens -------------------------------------------------------------------

    @Test
    void tokenFromRealLoginAuthenticatesUsersMe() throws Exception {
        String token = login("alice");
        String storedHash = userRepository.findByUsername("alice").orElseThrow().getPasswordHash();

        MvcResult result = me(token)
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(content().json("{\"id\":" + aliceId + ",\"role\":\"USER\"}", true))
                .andExpect(jsonPath("$", aMapWithSize(2)))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, containsString("no-store")))
                .andExpect(header().doesNotExist(HttpHeaders.SET_COOKIE))
                .andReturn();

        assertThat(result.getRequest().getSession(false)).isNull();
        assertThat(result.getResponse().getContentAsString())
                .doesNotContain(token, TestTokens.segments(token).get(2), PASSWORD, storedHash, "$2a$", "alice");
    }

    @Test
    void adminRoleFromTheDatabaseIsCarriedByTheTokenNotLookedUpAgain() throws Exception {
        jdbcTemplate.update("UPDATE users SET role = 'ADMIN' WHERE id = ?", aliceId);
        String adminToken = login("alice");
        // Demoting the account afterwards does not affect the already issued token.
        jdbcTemplate.update("UPDATE users SET role = 'USER' WHERE id = ?", aliceId);

        me(adminToken).andExpect(status().isOk()).andExpect(jsonPath("$.role").value("ADMIN"));
        assertThat(authenticationOf(me(adminToken)).getAuthorities())
                .extracting(Object::toString).containsExactly("ROLE_ADMIN");
    }

    @Test
    void subjectIsTheAuthenticatedNameAndRoleIsTheOnlyAuthority() throws Exception {
        JwtAuthenticationToken authentication = authenticationOf(me(login("alice")).andExpect(status().isOk()));

        assertThat(authentication.isAuthenticated()).isTrue();
        assertThat(authentication.getName()).isEqualTo(Long.toString(aliceId));
        assertThat(authentication.getPrincipal()).isInstanceOf(Jwt.class);
        assertThat(authentication.getToken().getSubject()).isEqualTo(Long.toString(aliceId));
        // Exactly one authority: no SCOPE_ authorities from the default converter.
        assertThat(authentication.getAuthorities()).extracting(Object::toString).containsExactly("ROLE_USER");
    }

    @Test
    void validCraftedTokenIsAcceptedSoTheRejectionsBelowAreNotVacuous() throws Exception {
        me(TestTokens.hs256(TestTokens.validClaims(CRAFTED_USER_ID, "USER")))
                .andExpect(status().isOk())
                .andExpect(content().json("{\"id\":" + CRAFTED_USER_ID + ",\"role\":\"USER\"}", true));
        me(TestTokens.hs256(TestTokens.validClaims(CRAFTED_USER_ID, "ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.role").value("ADMIN"));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("acceptedVariations")
    void standardVariationsAreAccepted(String description, Supplier<String> token) throws Exception {
        me(token.get()).andExpect(status().isOk()).andExpect(jsonPath("$.id").value(CRAFTED_USER_ID));
    }

    static Stream<Arguments> acceptedVariations() {
        long now = Instant.now().getEpochSecond();
        return Stream.of(
                Arguments.of("aud as a single string (RFC 7519)", token(claims -> claims.put("aud", JwtTokenService.AUDIENCE))),
                Arguments.of("nbf equal to iat", token(claims -> claims.put("nbf", claims.get("iat").asLong()))),
                Arguments.of("lifetime of exactly 15 minutes", token(claims -> {
                    claims.put("iat", now - 1);
                    claims.put("exp", now - 1 + 900);
                })),
                Arguments.of("unregistered extra claim", token(claims -> claims.put("jti", "demo-id"))));
    }

    // ---- Missing and malformed credentials ------------------------------------------------

    @Test
    void missingTokenGetsAPlainBearerChallenge() throws Exception {
        mockMvc.perform(get("/users/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, "Bearer"))
                .andExpect(header().doesNotExist(HttpHeaders.SET_COOKIE));
    }

    @ParameterizedTest
    @ValueSource(strings = {"Basic dXNlcjpwYXNzd29yZA==", "Token abc.def.ghi", "Digest username=\"x\"", "abc.def.ghi"})
    void otherAuthorizationSchemesAreIgnoredAndTreatedAsNoToken(String authorization) throws Exception {
        meWithAuthorization(authorization)
                .andExpect(status().isUnauthorized())
                .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, "Bearer"));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "Bearer", "Bearer ", "Bearer  ", "Bearer not-a-jwt", "Bearer a.b", "Bearer a.b.c", "Bearer a.b.c.d",
            "Bearer ..", "Bearer abc def", "Bearer ***", "Bearer e30.e30.", "Bearer e30.e30.e30"})
    void malformedBearerTokenIsRejected(String authorization) throws Exception {
        expectInvalidToken(meWithAuthorization(authorization));
    }

    /** DPoP-bound tokens are not supported: even a valid access token sent with the DPoP scheme is refused. */
    @Test
    void dpopSchemeIsRejected() throws Exception {
        String token = login("alice");

        for (String proof : new String[] {null, "not-a-proof", token}) {
            var request = get("/users/me").header(HttpHeaders.AUTHORIZATION, "DPoP " + token);
            if (proof != null) {
                request.header("DPoP", proof);
            }
            MvcResult result = mockMvc.perform(request)
                    .andExpect(status().isUnauthorized())
                    .andExpect(header().doesNotExist(HttpHeaders.SET_COOKIE))
                    .andReturn();
            assertThat(result.getResponse().getContentAsString()).doesNotContain(token);
            assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
        }
    }

    @Test
    void tokenInQueryOrFormParameterIsIgnored() throws Exception {
        String token = login("alice");
        mockMvc.perform(get("/users/me").param("access_token", token))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, "Bearer"));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("structurallyInvalidTokens")
    void structurallyInvalidTokenIsRejected(String description, Supplier<String> token) throws Exception {
        expectInvalidToken(me(token.get()));
    }

    static Stream<Arguments> structurallyInvalidTokens() {
        String claims = TestTokens.validClaims(CRAFTED_USER_ID, "USER").toString();
        return Stream.of(
                Arguments.of("header is not JSON", signed("not json", claims)),
                Arguments.of("payload is not JSON", signed(TestTokens.HS256_HEADER, "not json")),
                Arguments.of("payload is an array", signed(TestTokens.HS256_HEADER, "[]")),
                Arguments.of("payload is a string", signed(TestTokens.HS256_HEADER, "\"x\"")),
                Arguments.of("payload is null", signed(TestTokens.HS256_HEADER, "null")),
                Arguments.of("payload is empty", signed(TestTokens.HS256_HEADER, "")),
                Arguments.of("unexpected typ header", signed("{\"alg\":\"HS256\",\"typ\":\"at+jwt\"}", claims)),
                // Nimbus copies the typ value into its error message, which Spring Security uses as
                // the error_description. Characters RFC 6750 forbids there must not break the response.
                Arguments.of("typ header containing a quote", signed("{\"alg\":\"HS256\",\"typ\":\"x\\\"y\"}", claims)),
                Arguments.of("typ header containing a backslash", signed("{\"alg\":\"HS256\",\"typ\":\"x\\\\y\"}", claims)),
                Arguments.of("non-ASCII typ header", signed("{\"alg\":\"HS256\",\"typ\":\"é\"}", claims)),
                Arguments.of("unsupported crit header", signed("{\"alg\":\"HS256\",\"crit\":[\"exp\"],\"exp\":1}", claims)),
                Arguments.of("missing alg header", signed("{\"typ\":\"JWT\"}", claims)),
                Arguments.of("encrypted JWT (JWE) structure", (Supplier<String>) () ->
                        TestTokens.encode("{\"alg\":\"dir\",\"enc\":\"A256GCM\"}") + ".."
                                + TestTokens.encode("iv-iv-iv-iv-") + "." + TestTokens.encode("ciphertext") + "."
                                + TestTokens.encode("tag-tag-tag-tag-")));
    }

    // ---- Signature and algorithm --------------------------------------------------------

    @Test
    void tamperedPayloadIsRejected() throws Exception {
        List<String> parts = TestTokens.segments(login("alice"));
        ObjectNode payload = (ObjectNode) MAPPER.readTree(java.util.Base64.getUrlDecoder().decode(parts.get(1)));

        for (ObjectNode forged : List.of(
                payload.deepCopy().put("role", "ADMIN"),
                payload.deepCopy().put("sub", Long.toString(aliceId + 1)),
                payload.deepCopy().put("exp", payload.get("exp").asLong() + 3600))) {
            expectInvalidToken(me(parts.get(0) + "." + TestTokens.encode(forged.toString()) + "." + parts.get(2)));
        }
    }

    @Test
    void tamperedSignatureIsRejected() throws Exception {
        List<String> parts = TestTokens.segments(login("alice"));
        String signature = parts.get(2);
        String unsignedPart = parts.get(0) + "." + parts.get(1) + ".";
        char first = signature.charAt(0);

        expectInvalidToken(me(unsignedPart + (first == 'A' ? 'B' : 'A') + signature.substring(1)));
        expectInvalidToken(me(unsignedPart + signature.substring(0, signature.length() - 2)));
        expectInvalidToken(me(unsignedPart));
    }

    @Test
    void sameClaimsSignedWithADifferentKeyAreRejected() throws Exception {
        List<String> parts = TestTokens.segments(login("alice"));
        String payload = new String(java.util.Base64.getUrlDecoder().decode(parts.get(1)));

        expectInvalidToken(me(TestTokens.hmac(TestTokens.HS256_HEADER, payload, "HmacSHA256", TestTokens.OTHER_KEY)));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("unexpectedAlgorithms")
    void onlyHs256IsAccepted(String description, Supplier<String> token) throws Exception {
        expectInvalidToken(me(token.get()));
    }

    static Stream<Arguments> unexpectedAlgorithms() {
        ObjectNode claims = TestTokens.validClaims(CRAFTED_USER_ID, "USER");
        String payload = claims.toString();
        return Stream.of(
                Arguments.of("alg none, empty signature", (Supplier<String>) () -> TestTokens.unsigned(claims)),
                Arguments.of("alg none with an HS256 signature", signed("{\"alg\":\"none\",\"typ\":\"JWT\"}", payload)),
                Arguments.of("alg NONE", (Supplier<String>) () ->
                        TestTokens.encode("{\"alg\":\"NONE\"}") + "." + TestTokens.encode(payload) + "."),
                Arguments.of("HS384 with the correct key", (Supplier<String>) () ->
                        TestTokens.hmac("{\"alg\":\"HS384\",\"typ\":\"JWT\"}", payload, "HmacSHA384", TestTokens.TEST_KEY)),
                Arguments.of("HS512 with the correct key", (Supplier<String>) () ->
                        TestTokens.hmac("{\"alg\":\"HS512\",\"typ\":\"JWT\"}", payload, "HmacSHA512", TestTokens.TEST_KEY)),
                Arguments.of("RS256 with an unknown RSA key", (Supplier<String>) () -> TestTokens.rs256(claims)),
                Arguments.of("lower-case hs256", signed("{\"alg\":\"hs256\",\"typ\":\"JWT\"}", payload)));
    }

    // ---- Claims -------------------------------------------------------------------------

    @Test
    void expiredTokenIsRejectedWithZeroClockSkew() throws Exception {
        long now = Instant.now().getEpochSecond();
        // One second past exp. The default 60-second skew would still accept this token.
        expectInvalidToken(me(TestTokens.hs256(TestTokens.validClaims(CRAFTED_USER_ID, "USER")
                .put("iat", now - 60).put("exp", now - 1))));
        expectInvalidToken(me(TestTokens.hs256(TestTokens.validClaims(CRAFTED_USER_ID, "USER")
                .put("iat", now - 7200).put("exp", now - 7200 + 900))));
    }

    @Test
    void notYetValidTokenIsRejectedWithZeroClockSkew() throws Exception {
        long now = Instant.now().getEpochSecond();
        expectInvalidToken(me(TestTokens.hs256(TestTokens.validClaims(CRAFTED_USER_ID, "USER").put("nbf", now + 5))));
        expectInvalidToken(me(TestTokens.hs256(TestTokens.validClaims(CRAFTED_USER_ID, "USER").put("nbf", now + 600))));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("inconsistentTimestamps")
    void inconsistentTimestampsAreRejected(String description, Supplier<String> token) throws Exception {
        expectInvalidToken(me(token.get()));
    }

    static Stream<Arguments> inconsistentTimestamps() {
        long now = Instant.now().getEpochSecond();
        return Stream.of(
                Arguments.of("iat in the future", token(claims -> claims.put("iat", now + 60).put("exp", now + 600))),
                Arguments.of("exp before iat", token(claims -> claims.put("iat", now + 1200).put("exp", now + 600))),
                Arguments.of("exp equal to iat", token(claims -> claims.put("iat", now + 600).put("exp", now + 600))),
                Arguments.of("lifetime longer than 15 minutes", token(claims -> claims.put("iat", now).put("exp", now + 901))),
                Arguments.of("lifetime of ten years", token(claims -> claims.put("iat", now).put("exp", now + 315_360_000L))),
                Arguments.of("nbf before iat", token(claims -> claims.put("nbf", now - 60))));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("wrongIssuerOrAudience")
    void wrongIssuerOrAudienceIsRejected(String description, Supplier<String> token) throws Exception {
        expectInvalidToken(me(token.get()));
    }

    static Stream<Arguments> wrongIssuerOrAudience() {
        return Stream.of(
                Arguments.of("other issuer", token(claims -> claims.put("iss", "https://issuer.example"))),
                Arguments.of("issuer in different case", token(claims -> claims.put("iss", "Secure-Tasks-Api"))),
                Arguments.of("issuer with trailing space", token(claims -> claims.put("iss", "secure-tasks-api "))),
                Arguments.of("other audience", token(claims -> claims.putArray("aud").add("another-api"))),
                Arguments.of("other audience as string", token(claims -> claims.put("aud", "another-api"))),
                Arguments.of("empty audience list", token(claims -> claims.putArray("aud"))));
    }

    @ParameterizedTest
    @ValueSource(strings = {"iss", "aud", "sub", "iat", "exp", "role"})
    void missingRequiredClaimIsRejected(String claim) throws Exception {
        ObjectNode claims = TestTokens.validClaims(CRAFTED_USER_ID, "USER");
        claims.remove(claim);
        expectInvalidToken(me(TestTokens.hs256(claims)));
    }

    @ParameterizedTest(name = "{0} = {1}")
    @MethodSource("malformedClaims")
    void malformedOrMistypedClaimIsRejectedWithoutServerError(String claim, String rawJson) throws Exception {
        expectInvalidToken(me(TestTokens.hs256(
                TestTokens.withRawClaim(TestTokens.validClaims(CRAFTED_USER_ID, "USER"), claim, rawJson))));
    }

    static Stream<Arguments> malformedClaims() {
        return Stream.of(
                Arguments.of("exp", "\"tomorrow\""), Arguments.of("exp", "{}"), Arguments.of("exp", "[]"),
                Arguments.of("exp", "true"), Arguments.of("exp", "null"), Arguments.of("exp", "-1"),
                Arguments.of("exp", "1e300"), Arguments.of("exp", "9223372036854775807"),
                Arguments.of("iat", "\"now\""), Arguments.of("iat", "null"), Arguments.of("iat", "{}"),
                Arguments.of("iat", "1e300"),
                Arguments.of("nbf", "\"soon\""), Arguments.of("nbf", "{}"),
                Arguments.of("sub", "42"), Arguments.of("sub", "null"), Arguments.of("sub", "[\"1\"]"),
                Arguments.of("sub", "\"\""), Arguments.of("sub", "\"abc\""), Arguments.of("sub", "\"0\""),
                Arguments.of("sub", "\"-1\""), Arguments.of("sub", "\"+1\""), Arguments.of("sub", "\"01\""),
                Arguments.of("sub", "\" 1\""), Arguments.of("sub", "\"1 \""), Arguments.of("sub", "\"1.5\""),
                Arguments.of("sub", "\"1e3\""), Arguments.of("sub", "\"9223372036854775808\""),
                Arguments.of("sub", "\"١\""),
                Arguments.of("role", "\"admin\""), Arguments.of("role", "\"SUPERUSER\""),
                Arguments.of("role", "\"ROLE_ADMIN\""), Arguments.of("role", "\"\""),
                Arguments.of("role", "\"USER ADMIN\""), Arguments.of("role", "\"USER,ADMIN\""),
                Arguments.of("role", "\" USER\""), Arguments.of("role", "[\"ADMIN\"]"),
                Arguments.of("role", "[\"USER\",\"ADMIN\"]"), Arguments.of("role", "1"),
                Arguments.of("role", "true"), Arguments.of("role", "null"), Arguments.of("role", "{}"),
                Arguments.of("iss", "5"), Arguments.of("iss", "null"), Arguments.of("iss", "[\"secure-tasks-api\"]"),
                Arguments.of("aud", "5"), Arguments.of("aud", "[5]"), Arguments.of("aud", "{}"),
                Arguments.of("aud", "null"));
    }

    // ---- Public endpoints, sessions and context isolation ---------------------------------

    @Test
    void registrationAndLoginStillWorkWithoutAToken() throws Exception {
        long bobId = register("bob");
        me(login("bob")).andExpect(status().isOk()).andExpect(jsonPath("$.id").value(bobId));
    }

    @Test
    void validTokenOnPublicEndpointsIsHarmless() throws Exception {
        String token = login("alice");

        mockMvc.perform(post("/auth/login").header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON).content(credentials("alice")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").isString());
        mockMvc.perform(post("/auth/register").header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON).content(credentials("carol")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.role").value("USER"));
    }

    /**
     * Documented behavior: a bearer token is authenticated wherever it is sent. An invalid one
     * is rejected with 401 before the public login and registration handlers run.
     */
    @Test
    void invalidTokenOnPublicEndpointsIsRejectedBeforeTheHandlerRuns() throws Exception {
        String expired = TestTokens.hs256(TestTokens.validClaims(aliceId, "USER")
                .put("iat", Instant.now().getEpochSecond() - 1000).put("exp", Instant.now().getEpochSecond() - 100));

        expectInvalidToken(mockMvc.perform(post("/auth/login").header(HttpHeaders.AUTHORIZATION, "Bearer " + expired)
                .contentType(MediaType.APPLICATION_JSON).content(credentials("alice"))));
        expectInvalidToken(mockMvc.perform(post("/auth/register").header(HttpHeaders.AUTHORIZATION, "Bearer not-a-jwt")
                .contentType(MediaType.APPLICATION_JSON).content(credentials("dave"))));

        assertThat(userRepository.findByUsername("dave")).isEmpty();
    }

    @Test
    void securityContextDoesNotLeakBetweenRequests() throws Exception {
        long bobId = register("bob");
        String aliceToken = login("alice");
        String bobToken = login("bob");

        me(aliceToken).andExpect(jsonPath("$.id").value(aliceId));
        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();

        mockMvc.perform(get("/users/me")).andExpect(status().isUnauthorized());
        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();

        me(bobToken).andExpect(jsonPath("$.id").value(bobId));
        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();

        expectInvalidToken(me(bobToken + "x"));
        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();

        me(aliceToken).andExpect(jsonPath("$.id").value(aliceId));
        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
    }

    @Test
    void forbiddenCharactersInTheDecoderMessageFallBackToAGenericDescription() throws Exception {
        String token = TestTokens.hmac("{\"alg\":\"HS256\",\"typ\":\"x\\\"y\"}",
                TestTokens.validClaims(CRAFTED_USER_ID, "USER").toString(), "HmacSHA256", TestTokens.TEST_KEY);

        me(token).andExpect(status().isUnauthorized())
                .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, INVALID_TOKEN_CHALLENGE
                        + ", error_description=\"Invalid token\", error_uri=\"https://tools.ietf.org/html/rfc6750#section-3.1\""));
    }

    /**
     * The standard challenge carries Spring Security's diagnostic text in error_description
     * (for example "Signed JWT rejected: Invalid signature" or "Jwt expired at ..."). It must
     * never contain the token, its payload, the key, or claim values checked by this application.
     */
    @Test
    void rejectionsExposeNoTokenKeyOrClaimValues() throws Exception {
        String token = login("alice");
        List<String> parts = TestTokens.segments(token);
        long now = Instant.now().getEpochSecond();
        List<String> rejected = List.of(
                parts.get(0) + "." + parts.get(1) + ".AAAA" + parts.get(2).substring(4),
                TestTokens.hs256(TestTokens.validClaims(aliceId, "USER").put("iat", now - 1000).put("exp", now - 100)),
                TestTokens.hs256(TestTokens.validClaims(aliceId, "SUPERUSER")),
                TestTokens.hs256(TestTokens.validClaims(aliceId, "USER").put("iss", "https://issuer.example")));

        for (String candidate : rejected) {
            MvcResult result = me(candidate).andReturn();
            String everything = result.getResponse().getHeaderNames().stream()
                    .map(name -> name + ": " + result.getResponse().getHeaders(name))
                    .reduce("", String::concat) + result.getResponse().getContentAsString();

            assertThat(result.getResponse().getStatus()).isEqualTo(401);
            assertThat(result.getResponse().getHeader(HttpHeaders.WWW_AUTHENTICATE)).startsWith(INVALID_TOKEN_CHALLENGE);
            assertThat(result.getResponse().getContentAsString()).isEmpty();
            assertThat(everything).doesNotContain(
                    candidate, TestTokens.segments(candidate).get(1), TestTokens.segments(candidate).get(2),
                    TestJwtKeys.SIGNING_KEY_BASE64, "synthetic-test-only-hs256-key-00", "SUPERUSER", "issuer.example");
        }
    }

    // ---- Helpers ------------------------------------------------------------------------

    private static void expectInvalidToken(ResultActions result) throws Exception {
        result.andExpect(status().isUnauthorized())
                .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, startsWith(INVALID_TOKEN_CHALLENGE)))
                .andExpect(header().doesNotExist(HttpHeaders.SET_COOKIE))
                .andExpect(content().string(""));
    }

    private static JwtAuthenticationToken authenticationOf(ResultActions result) {
        SecurityContext context = (SecurityContext) result.andReturn().getRequest()
                .getAttribute(RequestAttributeSecurityContextRepository.DEFAULT_REQUEST_ATTR_NAME);
        assertThat(context).isNotNull();
        assertThat(context.getAuthentication()).isInstanceOf(JwtAuthenticationToken.class);
        return (JwtAuthenticationToken) context.getAuthentication();
    }

    private static Supplier<String> token(java.util.function.Consumer<ObjectNode> customizer) {
        return () -> {
            ObjectNode claims = TestTokens.validClaims(CRAFTED_USER_ID, "USER");
            customizer.accept(claims);
            return TestTokens.hs256(claims);
        };
    }

    private static Supplier<String> signed(String headerJson, String payloadJson) {
        return () -> TestTokens.hmac(headerJson, payloadJson, "HmacSHA256", TestTokens.TEST_KEY);
    }

    private ResultActions me(String token) throws Exception {
        return meWithAuthorization("Bearer " + token);
    }

    private ResultActions meWithAuthorization(String authorization) throws Exception {
        return mockMvc.perform(get("/users/me").header(HttpHeaders.AUTHORIZATION, authorization));
    }

    private long register(String username) throws Exception {
        String response = mockMvc.perform(post("/auth/register")
                        .contentType(MediaType.APPLICATION_JSON).content(credentials(username)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return MAPPER.readTree(response).get("id").asLong();
    }

    private String login(String username) throws Exception {
        String response = mockMvc.perform(post("/auth/login")
                        .contentType(MediaType.APPLICATION_JSON).content(credentials(username)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return MAPPER.readTree(response).get("accessToken").asText();
    }

    private static String credentials(String username) throws Exception {
        return MAPPER.writeValueAsString(Map.of("username", username, "password", PASSWORD));
    }
}
