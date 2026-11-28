package com.yahia.securetasks;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManagerFactory;
import java.time.Instant;
import java.util.Map;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Bearer authentication must not touch the password mechanism or PostgreSQL. The BCrypt
 * encoder is spied on, and Hibernate statistics count every JDBC statement Hibernate prepares.
 */
@SpringBootTest(properties = {
        "spring.jpa.properties.hibernate.generate_statistics=true",
        "logging.level.org.hibernate.engine.internal.StatisticalLoggingSessionEventListener=WARN"})
@AutoConfigureMockMvc
class BearerAuthenticationIsolationTests {

    private static final String PASSWORD = "demo-isolation-password-not-real";
    private static final ObjectMapper MAPPER = new ObjectMapper();

    @MockitoSpyBean
    private PasswordEncoder passwordEncoder;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private EntityManagerFactory entityManagerFactory;

    private Statistics statistics;

    @BeforeEach
    void setUp() {
        userRepository.deleteAll();
        statistics = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
    }

    @Test
    void bearerAuthenticationNeitherChecksPasswordsNorQueriesTheDatabase() throws Exception {
        String token = registerAndLogin("alice");
        // Positive controls: login really does use BCrypt and SQL, and both are being observed.
        verify(passwordEncoder, atLeastOnce()).matches(any(), any());
        assertThat(statistics.getPrepareStatementCount()).isPositive();

        clearInvocations(passwordEncoder);
        statistics.clear();
        long now = Instant.now().getEpochSecond();
        String expired = TestTokens.hs256(TestTokens.validClaims(1, "USER").put("iat", now - 1000).put("exp", now - 100));

        for (int i = 0; i < 3; i++) {
            me(token).andExpect(status().isOk());
        }
        me(token + "x").andExpect(status().isUnauthorized());
        me(expired).andExpect(status().isUnauthorized());
        me("not-a-jwt").andExpect(status().isUnauthorized());
        mockMvc.perform(get("/users/me")).andExpect(status().isUnauthorized());

        verifyNoInteractions(passwordEncoder);
        assertThat(statistics.getPrepareStatementCount()).isZero();
        assertThat(statistics.getQueryExecutionCount()).isZero();
        assertThat(statistics.getEntityLoadCount()).isZero();
    }

    /** Documented limitation: without a lookup, a token stays valid until exp even if the account is gone. */
    @Test
    void tokenRemainsUsableAfterTheAccountIsDeleted() throws Exception {
        String token = registerAndLogin("alice");
        long id = userRepository.findByUsername("alice").orElseThrow().getId();
        jdbcTemplate.update("DELETE FROM users");

        me(token).andExpect(status().isOk()).andExpect(jsonPath("$.id").value(id));
    }

    private String registerAndLogin(String username) throws Exception {
        String credentials = MAPPER.writeValueAsString(Map.of("username", username, "password", PASSWORD));
        mockMvc.perform(post("/auth/register").contentType(MediaType.APPLICATION_JSON).content(credentials))
                .andExpect(status().isCreated());
        String response = mockMvc.perform(post("/auth/login").contentType(MediaType.APPLICATION_JSON).content(credentials))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return MAPPER.readTree(response).get("accessToken").asText();
    }

    private org.springframework.test.web.servlet.ResultActions me(String token) throws Exception {
        return mockMvc.perform(get("/users/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + token));
    }
}
