package com.yahia.securetasks;

import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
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
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

/** Control and other non-printable characters in a login username stop at validation. */
@SpringBootTest
@AutoConfigureMockMvc
class LoginUsernameValidationTests {

    private static final String DEMO_PASSWORD = "demo-username-check-password-1";
    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Autowired
    private MockMvc mockMvc;

    @MockitoSpyBean
    private UserRepository userRepository;

    @Autowired
    private RegistrationService registrationService;

    @BeforeEach
    void registerAlice() {
        userRepository.deleteAll();
        registrationService.register(new RegistrationRequest("alice", DEMO_PASSWORD));
        clearInvocations(userRepository);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("forbiddenUsernames")
    void usernameWithForbiddenCharacterReturns400WithoutReachingTheRepository(String description, String username)
            throws Exception {
        login(username)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("Invalid request"))
                .andExpect(jsonPath("$.errors.username[0]").value("must not contain control characters"))
                .andExpect(jsonPath("$.accessToken").doesNotExist());

        verifyNoInteractions(userRepository);
    }

    static Stream<Arguments> forbiddenUsernames() {
        return Stream.of(
                Arguments.of("NUL at end", "alice" + (char) 0x00),
                Arguments.of("NUL at start", (char) 0x00 + "alice"),
                Arguments.of("NUL in middle", "ali" + (char) 0x00 + "ce"),
                Arguments.of("start of heading", "alice" + (char) 0x01),
                Arguments.of("tab", "ali\tce"),
                Arguments.of("line feed", "alice\nforged-log-line"),
                Arguments.of("carriage return", "alice\r"),
                Arguments.of("escape", "alice" + (char) 0x1B + "[31m"),
                Arguments.of("delete", "alice" + (char) 0x7F),
                Arguments.of("C1 next line", "alice" + (char) 0x85),
                Arguments.of("zero-width space", "ali" + (char) 0x200B + "ce"),
                Arguments.of("right-to-left override", "alice" + (char) 0x202E));
    }

    @Test
    void usernameWithEscapedUnpairedSurrogateReturns400WithoutReachingTheRepository() throws Exception {
        // Sent as a JSON escape: a raw lone surrogate would become '?' when the body is UTF-8 encoded.
        String body = "{\"username\":\"alice\\ud800\",\"password\":\"" + DEMO_PASSWORD + "\"}";

        mockMvc.perform(post("/auth/login").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.username[0]").value("must not contain control characters"));

        verifyNoInteractions(userRepository);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("legitimateUsernames")
    void legitimateUsernameStillAuthenticates(String username) throws Exception {
        login(username).andExpect(status().isOk());

        verify(userRepository).findByUsername("alice");
    }

    static Stream<String> legitimateUsernames() {
        return Stream.of("alice", "ALICE", "Alice");
    }

    @Test
    void printableButUnregistrableUsernameStillReturnsGeneric401() throws Exception {
        login("no such user@example").andExpect(status().isUnauthorized());
    }

    private ResultActions login(String username) throws Exception {
        // Jackson escapes control characters, so the request body is well-formed JSON.
        String body = MAPPER.writeValueAsString(Map.of("username", username, "password", DEMO_PASSWORD));
        return mockMvc.perform(post("/auth/login").contentType(MediaType.APPLICATION_JSON).content(body));
    }
}
