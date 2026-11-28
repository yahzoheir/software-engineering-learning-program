package com.yahia.securetasks;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.logging.LogLevel;
import org.springframework.boot.logging.LoggingSystem;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.MockMvcPrint;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultMatcher;

/**
 * Raises a parent logger to DEBUG or TRACE and checks that no secret reaches the output.
 * The narrower levels pinned in application.properties must survive that. This covers only
 * the configurations listed here, not every possible logging configuration.
 */
@SpringBootTest
// MockMvc's own request dump (printed when a test fails) is test tooling, not application logging.
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
@ExtendWith(OutputCaptureExtension.class)
class SensitiveLoggingTests {

    private static final String MARKER = "LEAKMARKER";
    private static final String UNREADABLE_DETAIL =
            "Request body is missing, malformed or contains unrecognized fields.";
    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private LoggingSystem loggingSystem;

    private String raisedLogger;

    @BeforeEach
    void deleteUsers() {
        userRepository.deleteAll();
    }

    @AfterEach
    void restoreLogLevel() {
        if (raisedLogger != null) {
            loggingSystem.setLogLevel(raisedLogger, "ROOT".equals(raisedLogger) ? LogLevel.INFO : null);
        }
    }

    @ParameterizedTest(name = "{0} at {1}")
    @CsvSource({
            "org.springframework.web, DEBUG",
            "org.springframework.web, TRACE",
            "org.springframework.security, TRACE",
            "org.springframework, TRACE",
            "ROOT, DEBUG"
    })
    void secretsStayOutOfLogs(String logger, LogLevel level, CapturedOutput output) throws Exception {
        raisedLogger = logger;
        loggingSystem.setLogLevel(logger, level);
        List<String> secrets = new ArrayList<>();
        secrets.add(MARKER);
        secrets.add(TestJwtKeys.SIGNING_KEY_BASE64);
        secrets.add("synthetic-test-only-hs256-key-00");

        for (String path : List.of("/auth/register", "/auth/login")) {
            // Validation failures: over the byte limit for both, too short for registration.
            send(path, json("alice", MARKER + "-too-long-" + "z".repeat(80)), status().isBadRequest());
            // A rejected username alongside a valid password.
            send(path, json("bad\nname", MARKER + "-beside-bad-name"), status().isBadRequest());

            // Malformed or unexpected JSON carrying the secret in different positions.
            for (String body : List.of(
                    "{\"username\":\"alice\",\"password\":" + MARKER + "}",
                    "{\"username\":\"alice\",\"password\":\"" + MARKER + "-unterminated",
                    "{\"username\":\"alice\",\"password\":\"" + MARKER + "\" oops}",
                    "{\"username\":\"alice\",\"password\":{\"value\":\"" + MARKER + "\"}}",
                    "{\"username\":\"alice\",\"password\":[\"" + MARKER + "\"]}",
                    "{\"username\":\"alice\",\"" + MARKER + "\":\"x\"}",
                    "{\"username\":\"alice\",\"password\":\"x\",\"role\":\"" + MARKER + "\"}",
                    "\"" + MARKER + "\"",
                    MARKER)) {
                send(path, body, status().isBadRequest());
            }
        }
        // The marker alone is 10 characters, below the 15-character registration minimum.
        send("/auth/register", json("alice", MARKER), status().isBadRequest());

        // Successful and rejected authentication.
        String password = MARKER + "-valid-password";
        send("/auth/register", json("alice", password), status().isCreated());
        send("/auth/register", json("alice", password), status().isConflict());
        send("/auth/login", json("alice", MARKER + "-wrong-password"), status().isUnauthorized());
        send("/auth/login", json("nobody", password), status().isUnauthorized());
        String response = send("/auth/login", json("alice", password), status().isOk());
        String token = MAPPER.readTree(response).get("accessToken").asText();
        String signature = token.substring(token.lastIndexOf('.') + 1);
        String tampered = token.substring(0, token.lastIndexOf('.') + 1) + (signature.startsWith("A") ? "B" : "A")
                + signature.substring(1);

        // Bearer authentication: accepted, rejected for a bad signature, and rejected as malformed.
        mockMvc.perform(get("/users/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk());
        mockMvc.perform(get("/users/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + tampered))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/users/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + MARKER + "-token"))
                .andExpect(status().isUnauthorized());

        // Task endpoints with the same token: create, list, read, a 404, rejected input and delete.
        String bearer = "Bearer " + token;
        String created = mockMvc.perform(post("/tasks").header(HttpHeaders.AUTHORIZATION, bearer)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"title\":\"logging check\"}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        long taskId = MAPPER.readTree(created).get("id").asLong();
        mockMvc.perform(get("/tasks").header(HttpHeaders.AUTHORIZATION, bearer)).andExpect(status().isOk());
        mockMvc.perform(get("/tasks/" + taskId).header(HttpHeaders.AUTHORIZATION, bearer)).andExpect(status().isOk());
        mockMvc.perform(get("/tasks/" + (taskId + 1000)).header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isNotFound());
        for (String body : List.of("{\"title\":\"\"}", "{\"title\":\"x\",\"ownerId\":1}", "{\"title\":")) {
            mockMvc.perform(post("/tasks").header(HttpHeaders.AUTHORIZATION, bearer)
                            .contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isBadRequest());
        }
        mockMvc.perform(delete("/tasks/" + taskId).header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isNoContent());
        mockMvc.perform(get("/tasks").header(HttpHeaders.AUTHORIZATION, "Bearer " + tampered))
                .andExpect(status().isUnauthorized());

        secrets.add(token);
        secrets.add(signature);
        secrets.add(tampered);
        secrets.add(userRepository.findByUsername("alice").orElseThrow().getPasswordHash());

        // Guards against a vacuous pass: verbose output really was being captured, and the
        // mitigation did not silence the rest of the framework's diagnostic logging.
        String diagnosticLogger = raisedLogger.equals("org.springframework.security")
                ? "FilterChainProxy" : "RequestResponseBodyMethodProcessor";
        assertThat(output.getAll()).containsPattern("(DEBUG|TRACE) [^\\n]*" + diagnosticLogger);
        List<String> leakingLines = output.getAll().lines()
                .filter(line -> secrets.stream().anyMatch(line::contains))
                .map(line -> line.substring(0, Math.min(line.length(), 200)))
                .toList();
        assertThat(leakingLines).isEmpty();
    }

    @ParameterizedTest
    @CsvSource({"/auth/register", "/auth/login"})
    void unreadableBodyResponseStaysGeneric(String path) throws Exception {
        mockMvc.perform(post(path).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"alice\",\"password\":" + MARKER + "}"))
                .andExpect(status().isBadRequest())
                .andExpect(content().string(org.hamcrest.Matchers.containsString(UNREADABLE_DETAIL)))
                .andExpect(content().string(org.hamcrest.Matchers.not(
                        org.hamcrest.Matchers.containsString(MARKER))));
    }

    private String send(String path, String body, ResultMatcher expected) throws Exception {
        return mockMvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(expected)
                .andReturn().getResponse().getContentAsString();
    }

    private static String json(String username, String password) throws Exception {
        return MAPPER.writeValueAsString(Map.of("username", username, "password", password));
    }
}
