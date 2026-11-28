package com.yahia.securetasks;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Map;
import java.util.TreeMap;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * The few task behaviors where the bytes on the wire matter, checked against a real embedded
 * Tomcat: the status a client actually receives (an exception escaping to the container would be
 * a real 500 here, while MockMvc rethrows it), the Location header exactly as sent, and
 * byte-identical 404 responses. Everything else is covered by {@link TaskOwnershipTests}.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class TaskServerTests {

    private static final String PASSWORD = "demo-server-tasks-password-1";
    private static final ObjectMapper MAPPER = new ObjectMapper();

    @LocalServerPort
    private int port;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private final HttpClient client = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build();

    @BeforeEach
    void deleteUsers() {
        userRepository.deleteAll();
    }

    @Test
    void unauthenticatedRequestsGet401OverRealHttp() throws Exception {
        for (HttpRequest request : new HttpRequest[] {
                build("GET", "/tasks", null, null),
                build("POST", "/tasks", null, "{\"title\":\"x\"}"),
                build("GET", "/tasks/1", null, null),
                build("DELETE", "/tasks/1", null, null)}) {
            HttpResponse<String> response = send(request);
            assertThat(response.statusCode()).as(request.method() + " " + request.uri()).isEqualTo(401);
            assertThat(response.headers().firstValue("WWW-Authenticate")).hasValue("Bearer");
        }
    }

    @Test
    void createReturns201WithARelativeLocationAndCrossUserAccessGetsIdentical404s() throws Exception {
        String alice = registerAndLogin("alice");
        String bob = registerAndLogin("bob");

        HttpResponse<String> created = send(build("POST", "/tasks", alice, "{\"title\":\"wire check\"}"));
        assertThat(created.statusCode()).isEqualTo(201);
        long id = MAPPER.readTree(created.body()).get("id").asLong();
        assertThat(created.headers().allValues("Location")).containsExactly("/tasks/" + id);
        assertThat(created.body()).doesNotContain(alice, PASSWORD);

        HttpResponse<String> bobWhileOwned = send(build("GET", "/tasks/" + id, bob, null));
        HttpResponse<String> bobDeleteWhileOwned = send(build("DELETE", "/tasks/" + id, bob, null));
        assertThat(send(build("GET", "/tasks/" + id, alice, null)).statusCode()).isEqualTo(200);
        assertThat(send(build("DELETE", "/tasks/" + id, alice, null)).statusCode()).isEqualTo(204);
        HttpResponse<String> bobAfterDeletion = send(build("GET", "/tasks/" + id, bob, null));

        assertThat(bobWhileOwned.statusCode()).isEqualTo(404);
        assertThat(bobDeleteWhileOwned.statusCode()).isEqualTo(404);
        assertThat(bobWhileOwned.body()).isEqualTo(bobAfterDeletion.body());
        assertThat(headersWithoutDate(bobWhileOwned)).isEqualTo(headersWithoutDate(bobAfterDeletion));
    }

    @Test
    void deletedAccountGets401NotA500AndNoTaskIsStored() throws Exception {
        String bob = registerAndLogin("bob");
        jdbcTemplate.update("DELETE FROM users WHERE username = 'bob'");

        HttpResponse<String> response = send(build("POST", "/tasks", bob, "{\"title\":\"orphan attempt\"}"));

        assertThat(response.statusCode()).isEqualTo(401);
        assertThat(response.headers().firstValue("WWW-Authenticate")).hasValueSatisfying(
                value -> assertThat(value).startsWith("Bearer error=\"invalid_token\""));
        assertThat(response.body()).doesNotContain(bob, "Exception", "fk_tasks_owner", "SQL");
        assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM tasks", Integer.class)).isZero();
    }

    private String registerAndLogin(String username) throws Exception {
        String credentials = MAPPER.writeValueAsString(Map.of("username", username, "password", PASSWORD));
        assertThat(send(build("POST", "/auth/register", null, credentials)).statusCode()).isEqualTo(201);
        HttpResponse<String> login = send(build("POST", "/auth/login", null, credentials));
        assertThat(login.statusCode()).isEqualTo(200);
        return MAPPER.readTree(login.body()).get("accessToken").asText();
    }

    private HttpRequest build(String method, String path, String token, String body) {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body));
        if (body != null) {
            builder.header("Content-Type", "application/json");
        }
        if (token != null) {
            builder.header("Authorization", "Bearer " + token);
        }
        return builder.build();
    }

    private HttpResponse<String> send(HttpRequest request) throws Exception {
        return client.send(request, HttpResponse.BodyHandlers.ofString());
    }

    private static Map<String, Object> headersWithoutDate(HttpResponse<String> response) {
        Map<String, Object> headers = new TreeMap<>(response.headers().map());
        headers.remove("date");
        return headers;
    }
}
