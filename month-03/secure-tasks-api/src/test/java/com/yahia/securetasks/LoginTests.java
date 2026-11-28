package com.yahia.securetasks;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.aMapWithSize;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

@SpringBootTest
@AutoConfigureMockMvc
@ExtendWith(OutputCaptureExtension.class)
class LoginTests {

    private static final String DEMO_PASSWORD = "demo-login-password-not-real-1";
    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private RegistrationService registrationService;

    @Autowired
    private AuthenticationManager authenticationManager;

    @Autowired
    private JwtProperties jwtProperties;

    private Long aliceId;

    @BeforeEach
    void registerAlice() {
        userRepository.deleteAll();
        aliceId = registrationService.register(new RegistrationRequest("alice", DEMO_PASSWORD)).id();
    }

    @Test
    void testsUseTheSyntheticSigningKey() {
        assertThat(jwtProperties.signingKey()).isEqualTo(TestJwtKeys.SIGNING_KEY_BASE64);
    }

    @Test
    void successfulLoginReturnsBearerTokenWithoutCredentialsSessionOrCaching() throws Exception {
        String storedHash = userRepository.findByUsername("alice").orElseThrow().getPasswordHash();

        MvcResult result = login(json("alice", DEMO_PASSWORD))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$", aMapWithSize(3)))
                .andExpect(jsonPath("$.accessToken").isString())
                .andExpect(jsonPath("$.tokenType").value("Bearer"))
                .andExpect(jsonPath("$.expiresIn").value(900))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, containsString("no-store")))
                .andExpect(header().string(HttpHeaders.PRAGMA, "no-cache"))
                .andExpect(header().doesNotExist(HttpHeaders.SET_COOKIE))
                .andExpect(content().string(not(containsString(DEMO_PASSWORD))))
                .andExpect(content().string(not(containsString(storedHash))))
                .andExpect(content().string(not(containsString("$2a$"))))
                .andReturn();

        assertThat(result.getRequest().getSession(false)).isNull();
    }

    @Test
    void incorrectPasswordReturnsGeneric401() throws Exception {
        login(json("alice", "wrong-demo-password-123"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.title").value("Authentication failed"))
                .andExpect(jsonPath("$.detail").value("Invalid username or password."))
                .andExpect(jsonPath("$.accessToken").doesNotExist())
                .andExpect(header().doesNotExist(HttpHeaders.SET_COOKIE));
    }

    @Test
    void nonexistentAccountReturnsGeneric401() throws Exception {
        login(json("nobody", DEMO_PASSWORD))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.title").value("Authentication failed"))
                .andExpect(jsonPath("$.detail").value("Invalid username or password."))
                .andExpect(jsonPath("$.accessToken").doesNotExist());
    }

    @Test
    void wrongPasswordAndUnknownAccountResponsesAreIdentical() throws Exception {
        MvcResult wrongPassword = login(json("alice", "wrong-demo-password-123")).andReturn();
        MvcResult unknownAccount = login(json("nobody", "wrong-demo-password-123")).andReturn();

        assertThat(wrongPassword.getResponse().getStatus()).isEqualTo(401);
        assertThat(unknownAccount.getResponse().getStatus()).isEqualTo(401);
        assertThat(unknownAccount.getResponse().getContentAsString())
                .isEqualTo(wrongPassword.getResponse().getContentAsString());
        assertThat(unknownAccount.getResponse().getContentType())
                .isEqualTo(wrongPassword.getResponse().getContentType());
        assertThat(unknownAccount.getResponse().getHeaderNames())
                .containsExactlyInAnyOrderElementsOf(wrongPassword.getResponse().getHeaderNames());
        assertThat(wrongPassword.getResponse().getContentAsString())
                .doesNotContain("alice", "nobody", "wrong-demo-password-123");
    }

    @Test
    void usernameIsNormalizedLikeRegistration() throws Exception {
        String token = accessToken(login(json("ALICE", DEMO_PASSWORD)).andExpect(status().isOk()));

        assertThat(TestJwtKeys.independentDecoder().decode(token).getSubject()).isEqualTo(aliceId.toString());
    }

    @Test
    void passwordIsComparedExactlyWithoutTrimming() throws Exception {
        String padded = "  padded-demo-password  ";
        registrationService.register(new RegistrationRequest("bob", padded));

        login(json("bob", padded.strip())).andExpect(status().isUnauthorized());
        login(json("alice", " " + DEMO_PASSWORD)).andExpect(status().isUnauthorized());
        login(json("bob", padded)).andExpect(status().isOk());
    }

    @Test
    void passwordOver72BytesIsRejectedInsteadOfTruncated() throws Exception {
        // BCrypt only reads the first 72 bytes. Without the length check, the 73-byte variant
        // below would match the stored 72-byte password (see LoginComponentTests).
        String exactly72Bytes = "é".repeat(36);
        registrationService.register(new RegistrationRequest("carol", exactly72Bytes));

        login(json("carol", exactly72Bytes + "x"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.password[0]").value("must not exceed 72 bytes when UTF-8 encoded"))
                .andExpect(jsonPath("$.accessToken").doesNotExist());
        login(json("carol", exactly72Bytes)).andExpect(status().isOk());
    }

    @Test
    void longerPasswordWithinTheLimitDoesNotMatch() throws Exception {
        login(json("alice", DEMO_PASSWORD + "x")).andExpect(status().isUnauthorized());
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("invalidRequests")
    void malformedOrInvalidRequestReturns400WithoutToken(String description, String body) throws Exception {
        login(body)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("Invalid request"))
                .andExpect(jsonPath("$.accessToken").doesNotExist());
    }

    static Stream<Arguments> invalidRequests() throws Exception {
        return Stream.of(
                Arguments.of("missing username", "{\"password\":\"" + DEMO_PASSWORD + "\"}"),
                Arguments.of("null username", "{\"username\":null,\"password\":\"" + DEMO_PASSWORD + "\"}"),
                Arguments.of("blank username", toJson("   ", DEMO_PASSWORD)),
                Arguments.of("username longer than 32", toJson("a".repeat(33), DEMO_PASSWORD)),
                Arguments.of("missing password", "{\"username\":\"alice\"}"),
                Arguments.of("empty password", toJson("alice", "")),
                Arguments.of("password over 72 UTF-8 bytes", toJson("alice", "p".repeat(73))),
                Arguments.of("malformed JSON", "{\"username\":"),
                Arguments.of("empty body", ""),
                Arguments.of("JSON array", "[]"),
                Arguments.of("client-supplied role", withExtraField("role", "ADMIN")),
                Arguments.of("client-supplied subject", withExtraField("sub", "1")));
    }

    @Test
    void validationErrorsDoNotEchoSubmittedPassword() throws Exception {
        String tooLong = "secret-demo-value-".repeat(5);
        login(json("alice", tooLong))
                .andExpect(status().isBadRequest())
                .andExpect(content().string(not(containsString(tooLong))));
    }

    @Test
    void onlyPostIsPublicOnTheLoginPath() throws Exception {
        mockMvc.perform(get("/auth/login")).andExpect(status().isUnauthorized());
    }

    /** Phase 3: issued tokens are accepted. Before, every protected request returned 401. */
    @Test
    void issuedTokenIsAcceptedOnProtectedEndpoints() throws Exception {
        String token = accessToken(login(json("alice", DEMO_PASSWORD)));

        mockMvc.perform(get("/users/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(aliceId));
        // Phase 4: /tasks now exists (it was 404 in Phase 3). Alice has no tasks yet.
        mockMvc.perform(get("/tasks").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(content().json("[]", true));
    }

    @Test
    void authenticationManagerErasesCredentialsFromTheResult() {
        Authentication result = authenticationManager.authenticate(
                UsernamePasswordAuthenticationToken.unauthenticated("alice", DEMO_PASSWORD));

        assertThat(result.isAuthenticated()).isTrue();
        assertThat(result.getCredentials()).isNull();
        AuthenticatedAccount account = (AuthenticatedAccount) result.getPrincipal();
        assertThat(account.getPassword()).isNull();
        assertThat(account.getId()).isEqualTo(aliceId);
        assertThat(account.getRole()).isEqualTo(Role.USER);
    }

    @Test
    void loginLogsContainNoPasswordHashOrToken(CapturedOutput output) throws Exception {
        String storedHash = userRepository.findByUsername("alice").orElseThrow().getPasswordHash();

        String token = accessToken(login(json("alice", DEMO_PASSWORD)).andExpect(status().isOk()));
        login(json("alice", "wrong-demo-password-123")).andExpect(status().isUnauthorized());
        login(json("nobody", "wrong-demo-password-123")).andExpect(status().isUnauthorized());

        assertThat(output.getAll())
                .doesNotContain(DEMO_PASSWORD)
                .doesNotContain("wrong-demo-password-123")
                .doesNotContain(storedHash)
                .doesNotContain(token);
    }

    private ResultActions login(String body) throws Exception {
        return mockMvc.perform(post("/auth/login").contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private static String accessToken(ResultActions result) throws Exception {
        return MAPPER.readTree(result.andReturn().getResponse().getContentAsString()).get("accessToken").asText();
    }

    private static String json(String username, String password) throws Exception {
        return toJson(username, password);
    }

    private static String toJson(String username, String password) throws Exception {
        Map<String, String> body = new LinkedHashMap<>();
        body.put("username", username);
        body.put("password", password);
        return MAPPER.writeValueAsString(body);
    }

    private static String withExtraField(String field, String value) throws Exception {
        Map<String, String> body = new LinkedHashMap<>();
        body.put("username", "alice");
        body.put("password", DEMO_PASSWORD);
        body.put(field, value);
        return MAPPER.writeValueAsString(body);
    }
}
