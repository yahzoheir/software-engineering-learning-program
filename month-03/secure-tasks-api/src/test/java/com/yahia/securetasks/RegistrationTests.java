package com.yahia.securetasks;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.aMapWithSize;
import static org.hamcrest.Matchers.hasKey;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.Environment;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

@SpringBootTest
@AutoConfigureMockMvc
class RegistrationTests {

    private static final String DEMO_PASSWORD = "demo-registration-password-1";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private Environment environment;

    @BeforeEach
    void deleteUsers() {
        userRepository.deleteAll();
    }

    @Test
    void testsUseDisposableContainerDatabase() {
        assertThat(environment.getProperty("spring.datasource.url")).startsWith("jdbc:tc:");
    }

    @Test
    void successfulRegistrationReturns201WithSafeAccountInformation() throws Exception {
        register(json("alice", DEMO_PASSWORD))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$", aMapWithSize(3)))
                .andExpect(jsonPath("$.id").isNumber())
                .andExpect(jsonPath("$.username").value("alice"))
                .andExpect(jsonPath("$.role").value("USER"))
                .andExpect(jsonPath("$", not(hasKey("password"))))
                .andExpect(jsonPath("$", not(hasKey("passwordHash"))))
                .andExpect(content().string(not(org.hamcrest.Matchers.containsString("$2a$"))))
                .andExpect(content().string(not(org.hamcrest.Matchers.containsString(DEMO_PASSWORD))));
    }

    @Test
    void passwordIsPersistedAsBcryptHashWithUserRole() throws Exception {
        register(json("alice", DEMO_PASSWORD)).andExpect(status().isCreated());

        List<User> users = userRepository.findAll();
        assertThat(users).hasSize(1);
        User stored = users.getFirst();
        assertThat(stored.getId()).isNotNull();
        assertThat(stored.getRole()).isEqualTo(Role.USER);
        assertThat(stored.getPasswordHash())
                .isNotEqualTo(DEMO_PASSWORD)
                .startsWith("$2a$10$")
                .hasSize(60);
        assertThat(passwordEncoder.matches(DEMO_PASSWORD, stored.getPasswordHash())).isTrue();
    }

    @Test
    void usernameIsNormalizedToLowercase() throws Exception {
        register(json("Alice.Smith", DEMO_PASSWORD))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.username").value("alice.smith"));
    }

    @Test
    void duplicateUsernameReturns409() throws Exception {
        register(json("alice", DEMO_PASSWORD)).andExpect(status().isCreated());

        register(json("alice", "another-demo-password-2"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.title").value("Duplicate username"))
                .andExpect(content().string(not(org.hamcrest.Matchers.containsString("another-demo-password-2"))));

        assertThat(userRepository.count()).isEqualTo(1);
    }

    @Test
    void duplicateUsernameDifferingOnlyInCaseReturns409() throws Exception {
        register(json("alice", DEMO_PASSWORD)).andExpect(status().isCreated());

        register(json("ALICE", DEMO_PASSWORD)).andExpect(status().isConflict());

        assertThat(userRepository.count()).isEqualTo(1);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("invalidRequests")
    void invalidRequestReturns400AndCreatesNoAccount(String description, String body) throws Exception {
        register(body)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("Invalid request"));

        assertThat(userRepository.count()).isZero();
    }

    static Stream<Arguments> invalidRequests() throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        return Stream.of(
                Arguments.of("blank username", toJson(mapper, "", DEMO_PASSWORD)),
                Arguments.of("username shorter than 3", toJson(mapper, "ab", DEMO_PASSWORD)),
                Arguments.of("username longer than 32", toJson(mapper, "a".repeat(33), DEMO_PASSWORD)),
                Arguments.of("username with space", toJson(mapper, "bad name", DEMO_PASSWORD)),
                Arguments.of("username with symbol", toJson(mapper, "bad@name", DEMO_PASSWORD)),
                Arguments.of("username with non-ASCII letter", toJson(mapper, "josé", DEMO_PASSWORD)),
                Arguments.of("missing username", "{\"password\":\"" + DEMO_PASSWORD + "\"}"),
                Arguments.of("password shorter than 15", toJson(mapper, "alice", "fourteen-chars")),
                Arguments.of("password longer than 64", toJson(mapper, "alice", "p".repeat(65))),
                Arguments.of("password within 64 chars but over 72 UTF-8 bytes",
                        toJson(mapper, "alice", "é".repeat(37))),
                Arguments.of("blank password", toJson(mapper, "alice", " ".repeat(20))),
                Arguments.of("missing password", "{\"username\":\"alice\"}"),
                Arguments.of("malformed JSON", "{\"username\":"),
                Arguments.of("empty body", ""),
                Arguments.of("JSON array", "[]"));
    }

    @Test
    void passwordAtExactly72Utf8BytesIsAccepted() throws Exception {
        register(json("alice", "é".repeat(36))).andExpect(status().isCreated());
    }

    @Test
    void validationErrorsDoNotEchoSubmittedPassword() throws Exception {
        String tooShort = "short-demo-pw";
        register(json("alice", tooShort))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.password").isArray())
                .andExpect(content().string(not(org.hamcrest.Matchers.containsString(tooShort))));

        String tooManyBytes = "é".repeat(37);
        register(json("alice", tooManyBytes))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.password[0]")
                        .value("must not exceed 72 bytes when UTF-8 encoded"))
                .andExpect(content().string(not(org.hamcrest.Matchers.containsString(tooManyBytes))));
    }

    @ParameterizedTest(name = "extra field {0}")
    @MethodSource("privilegedFields")
    void requestWithUndeclaredPrivilegedFieldIsRejected(String field, Object value) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("username", "mallory");
        body.put("password", DEMO_PASSWORD);
        body.put(field, value);

        register(objectMapper.writeValueAsString(body)).andExpect(status().isBadRequest());

        assertThat(userRepository.count()).isZero();
    }

    static Stream<Arguments> privilegedFields() {
        return Stream.of(
                Arguments.of("role", "ADMIN"),
                Arguments.of("id", 999),
                Arguments.of("passwordHash", "$2a$10$abcdefghijklmnopqrstuuabcdefghijklmnopqrstuvwxyz01234"));
    }

    private ResultActions register(String body) throws Exception {
        return mockMvc.perform(post("/auth/register")
                .contentType(MediaType.APPLICATION_JSON)
                .content(body));
    }

    private String json(String username, String password) throws Exception {
        return toJson(objectMapper, username, password);
    }

    private static String toJson(ObjectMapper mapper, String username, String password) throws Exception {
        Map<String, String> body = new LinkedHashMap<>();
        body.put("username", username);
        body.put("password", password);
        return mapper.writeValueAsString(body);
    }
}
