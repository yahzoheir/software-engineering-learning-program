package com.yahia.securetasks;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.aMapWithSize;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

/**
 * Ownership of tasks across two independently registered accounts. Every token comes from a
 * real POST /auth/login; no Spring Security test helper (jwt(), @WithMockUser) is used.
 */
@SpringBootTest
@AutoConfigureMockMvc
class TaskOwnershipTests {

    private static final String PASSWORD = "demo-tasks-password-not-real-1";
    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private long aliceId;
    private long bobId;
    private String alice;
    private String bob;

    @BeforeEach
    void registerAliceAndBob() throws Exception {
        // Deleting the users also deletes their tasks (ON DELETE CASCADE).
        userRepository.deleteAll();
        aliceId = register("alice");
        bobId = register("bob");
        alice = login("alice");
        bob = login("bob");
    }

    // ---- Authentication -------------------------------------------------------------------

    @ParameterizedTest(name = "{0} {1}")
    @CsvSource({"GET, /tasks", "POST, /tasks", "GET, /tasks/1", "DELETE, /tasks/1"})
    void unauthenticatedTaskRequestsReturn401(String method, String path) throws Exception {
        long existing = createTask(alice, "still here");

        mockMvc.perform(request(HttpMethod.valueOf(method), path.replace("1", Long.toString(existing)))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"title\":\"anonymous\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, "Bearer"));

        assertThat(titlesInDatabase()).containsExactly("still here");
    }

    // ---- The owner's own tasks ------------------------------------------------------------

    @Test
    void aliceCanCreateListRetrieveAndDeleteHerOwnTasks() throws Exception {
        MockHttpServletResponse created = createAs(alice, "{\"title\":\"Write the report\"}")
                .andExpect(status().isCreated())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$", aMapWithSize(3)))
                .andExpect(jsonPath("$.title").value("Write the report"))
                .andExpect(jsonPath("$.createdAt").isString())
                .andReturn().getResponse();
        long id = MAPPER.readTree(created.getContentAsString()).get("id").asLong();
        assertThat(created.getHeader(HttpHeaders.LOCATION)).isEqualTo("/tasks/" + id);
        assertNoSecrets(created.getContentAsString(), alice);

        // The stored owner is the token's subject.
        Map<String, Object> row = taskRow(id);
        assertThat(row.get("owner_id")).isEqualTo(aliceId);
        assertThat(row.get("title")).isEqualTo("Write the report");
        assertThat(row.get("created_at")).isNotNull();

        getAs(alice, "/tasks")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].id").value(id))
                .andExpect(jsonPath("$[0].title").value("Write the report"));
        String single = getAs(alice, "/tasks/" + id)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(id))
                .andExpect(jsonPath("$.title").value("Write the report"))
                .andReturn().getResponse().getContentAsString();
        assertThat(MAPPER.readTree(single)).isEqualTo(MAPPER.readTree(created.getContentAsString()));

        deleteAs(alice, "/tasks/" + id)
                .andExpect(status().isNoContent())
                .andExpect(content().string(""));

        getAs(alice, "/tasks/" + id).andExpect(status().isNotFound());
        getAs(alice, "/tasks").andExpect(status().isOk()).andExpect(content().json("[]", true));
        assertThat(countTasks()).isZero();
    }

    @Test
    void emptyTaskListIsAnEmptyJsonArray() throws Exception {
        String body = getAs(alice, "/tasks")
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andReturn().getResponse().getContentAsString();

        assertThat(body).isEqualTo("[]");
    }

    @Test
    void titleOfExactly200CharactersIsAccepted() throws Exception {
        String title = "t".repeat(200);
        createAs(alice, json(Map.of("title", title)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.title").value(title));
    }

    // ---- Cross-user isolation -------------------------------------------------------------

    @Test
    void eachUserListsOnlyTheirOwnTasks() throws Exception {
        long a1 = createTask(alice, "alice one");
        long b1 = createTask(bob, "bob one");
        long a2 = createTask(alice, "alice two");

        assertThat(listIds(alice)).containsExactly(a1, a2);
        assertThat(listIds(bob)).containsExactly(b1);
        getAs(alice, "/tasks").andExpect(jsonPath("$[*].title").value(
                org.hamcrest.Matchers.contains("alice one", "alice two")));
        getAs(bob, "/tasks").andExpect(jsonPath("$[*].title").value(
                org.hamcrest.Matchers.contains("bob one")));
    }

    @Test
    void bobCannotRetrieveOrDeleteAlicesTask() throws Exception {
        long id = createTask(alice, "private to alice");
        Map<String, Object> before = taskRow(id);

        getAs(bob, "/tasks/" + id).andExpect(status().isNotFound());
        deleteAs(bob, "/tasks/" + id).andExpect(status().isNotFound());

        // The failed deletion changed nothing: same row, same owner, same title and timestamp.
        assertThat(taskRow(id)).isEqualTo(before);
        assertThat(countTasks()).isEqualTo(1);
        getAs(alice, "/tasks/" + id).andExpect(status().isOk()).andExpect(jsonPath("$.title").value("private to alice"));
        assertThat(listIds(bob)).isEmpty();
    }

    @Test
    void anotherUsersTaskAndAMissingTaskGetIdentical404Responses() throws Exception {
        long id = createTask(alice, "probe target");

        // The same ID, first while it belongs to Alice, then after it no longer exists at all.
        Exchange getWhileOwnedByAlice = exchange(getAs(bob, "/tasks/" + id));
        Exchange deleteWhileOwnedByAlice = exchange(deleteAs(bob, "/tasks/" + id));
        deleteAs(alice, "/tasks/" + id).andExpect(status().isNoContent());
        Exchange getAfterDeletion = exchange(getAs(bob, "/tasks/" + id));
        Exchange deleteAfterDeletion = exchange(deleteAs(bob, "/tasks/" + id));

        assertThat(getWhileOwnedByAlice.status()).isEqualTo(404);
        assertThat(getWhileOwnedByAlice).isEqualTo(getAfterDeletion);
        assertThat(deleteWhileOwnedByAlice).isEqualTo(deleteAfterDeletion);
        assertThat(getWhileOwnedByAlice.body()).contains("\"detail\":\"Task not found.\"")
                .doesNotContain("alice", "probe target");

        // An ID that never existed differs only in the request path echoed as "instance".
        long createdForBob = createTask(bob, "bob owns this");
        long neverExisted = createdForBob + 1000;
        Exchange missing = exchange(getAs(bob, "/tasks/" + neverExisted));
        assertThat(missing.status()).isEqualTo(404);
        assertThat(missing.headers()).isEqualTo(getAfterDeletion.headers());
        assertThat(missing.body().replace("/tasks/" + neverExisted, "/tasks/{id}"))
                .isEqualTo(getAfterDeletion.body().replace("/tasks/" + id, "/tasks/{id}"));
    }

    // ---- Client-supplied ownership --------------------------------------------------------

    @ParameterizedTest
    @ValueSource(strings = {
            "{\"title\":\"x\",\"ownerId\":%BOB%}",
            "{\"title\":\"x\",\"owner_id\":%BOB%}",
            "{\"title\":\"x\",\"ownerid\":%BOB%}",
            "{\"title\":\"x\",\"OwnerId\":%BOB%}",
            "{\"title\":\"x\",\"owner\":{\"id\":%BOB%}}",
            "{\"title\":\"x\",\"userId\":%BOB%}",
            "{\"title\":\"x\",\"role\":\"ADMIN\"}",
            "{\"title\":\"x\",\"id\":1}",
            "{\"title\":\"x\",\"createdAt\":\"2000-01-01T00:00:00Z\"}",
            "{\"ownerId\":%BOB%,\"title\":\"x\"}"})
    void clientSuppliedOwnershipAndServerFieldsAreRejected(String template) throws Exception {
        createAs(alice, template.replace("%BOB%", Long.toString(bobId)))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));

        assertThat(countTasks()).isZero();
        assertThat(listIds(bob)).isEmpty();
    }

    // ---- Invalid input --------------------------------------------------------------------

    @ParameterizedTest
    @ValueSource(strings = {
            "{}",
            "{\"title\":null}",
            "{\"title\":\"\"}",
            "{\"title\":\"   \"}",
            "{\"title\":\"\\t\"}",
            "{\"title\":\"line\\nbreak\"}",
            "{\"title\":\"nul\\u0000byte\"}",
            "{\"title\":\"%LONG%\"}",
            "{\"title\":[\"x\"]}",
            "{\"title\":{\"value\":\"x\"}}",
            "{\"title\":\"x\"",
            "[]",
            "\"x\"",
            "null",
            ""})
    void invalidTaskInputReturns400(String body) throws Exception {
        createAs(alice, body.replace("%LONG%", "t".repeat(201)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("Invalid request"));

        assertThat(countTasks()).isZero();
    }

    @ParameterizedTest
    @ValueSource(strings = {"abc", "1.5", "99999999999999999999"})
    void nonNumericOrOutOfRangeTaskIdReturns400(String id) throws Exception {
        getAs(alice, "/tasks/" + id).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Request path contains an invalid value."));
        deleteAs(alice, "/tasks/" + id).andExpect(status().isBadRequest());
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "-1", "9223372036854775807"})
    void wellFormedButUnknownTaskIdReturns404(String id) throws Exception {
        getAs(alice, "/tasks/" + id).andExpect(status().isNotFound());
        deleteAs(alice, "/tasks/" + id).andExpect(status().isNotFound());
    }

    // ---- Roles ----------------------------------------------------------------------------

    @Test
    void adminTokenDoesNotBypassOwnership() throws Exception {
        long bobsTask = createTask(bob, "bob's task");
        Map<String, Object> before = taskRow(bobsTask);
        jdbcTemplate.update("UPDATE users SET role = 'ADMIN' WHERE id = ?", aliceId);
        String admin = login("alice");
        getAs(admin, "/users/me").andExpect(jsonPath("$.role").value("ADMIN"));
        long adminsTask = createTask(admin, "admin's own task");

        getAs(admin, "/tasks/" + bobsTask).andExpect(status().isNotFound());
        deleteAs(admin, "/tasks/" + bobsTask).andExpect(status().isNotFound());
        assertThat(listIds(admin)).containsExactly(adminsTask);

        assertThat(taskRow(bobsTask)).isEqualTo(before);
        assertThat(listIds(bob)).containsExactly(bobsTask);
        assertThat(taskRow(adminsTask).get("owner_id")).isEqualTo(aliceId);
    }

    // ---- Deleted accounts -----------------------------------------------------------------

    @Test
    void tokenOfADeletedAccountCannotCreateAnOrphanedTask() throws Exception {
        long alicesTask = createTask(alice, "unaffected");
        jdbcTemplate.update("DELETE FROM users WHERE id = ?", bobId);

        String body = createAs(bob, "{\"title\":\"orphan attempt\"}")
                .andExpect(status().isUnauthorized())
                .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE,
                        "Bearer error=\"invalid_token\", error_description=\"The account no longer exists\""))
                .andExpect(jsonPath("$.detail").value("The account for this access token no longer exists."))
                .andReturn().getResponse().getContentAsString();
        assertNoSecrets(body, bob);

        assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM tasks WHERE owner_id = ?", Integer.class, bobId))
                .isZero();
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM tasks t LEFT JOIN users u ON u.id = t.owner_id WHERE u.id IS NULL", Integer.class))
                .isZero();
        assertThat(titlesInDatabase()).containsExactly("unaffected");

        // Reads and deletes are owner-scoped, so they find nothing rather than failing.
        getAs(bob, "/tasks").andExpect(status().isOk()).andExpect(content().json("[]", true));
        getAs(bob, "/tasks/" + alicesTask).andExpect(status().isNotFound());
        deleteAs(bob, "/tasks/" + alicesTask).andExpect(status().isNotFound());
    }

    @Test
    void deletingAnAccountDeletesItsTasks() throws Exception {
        createTask(alice, "alice one");
        createTask(alice, "alice two");
        long bobsTask = createTask(bob, "bob one");

        jdbcTemplate.update("DELETE FROM users WHERE id = ?", aliceId);

        assertThat(countTasks()).isEqualTo(1);
        assertThat(listIds(bob)).containsExactly(bobsTask);
    }

    // ---- Helpers --------------------------------------------------------------------------

    private record Exchange(int status, Map<String, List<String>> headers, String body) {
    }

    private static Exchange exchange(ResultActions actions) throws Exception {
        MockHttpServletResponse response = actions.andReturn().getResponse();
        Map<String, List<String>> headers = new LinkedHashMap<>();
        for (String name : response.getHeaderNames()) {
            headers.put(name, response.getHeaders(name));
        }
        return new Exchange(response.getStatus(), headers, response.getContentAsString());
    }

    private void assertNoSecrets(String body, String token) {
        assertThat(body).doesNotContain(token, TestTokens.segments(token).get(2), PASSWORD, "$2a$",
                TestJwtKeys.SIGNING_KEY_BASE64, "password");
        for (String hash : jdbcTemplate.queryForList("SELECT password_hash FROM users", String.class)) {
            assertThat(body).doesNotContain(hash);
        }
    }

    private long register(String username) throws Exception {
        String response = mockMvc.perform(post("/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("username", username, "password", PASSWORD))))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return MAPPER.readTree(response).get("id").asLong();
    }

    private String login(String username) throws Exception {
        String response = mockMvc.perform(post("/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("username", username, "password", PASSWORD))))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return MAPPER.readTree(response).get("accessToken").asText();
    }

    private long createTask(String token, String title) throws Exception {
        String response = createAs(token, json(Map.of("title", title)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return MAPPER.readTree(response).get("id").asLong();
    }

    private List<Long> listIds(String token) throws Exception {
        String response = getAs(token, "/tasks").andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        JsonNode array = MAPPER.readTree(response);
        assertThat(array.isArray()).isTrue();
        return java.util.stream.StreamSupport.stream(array.spliterator(), false).map(node -> node.get("id").asLong()).toList();
    }

    private ResultActions createAs(String token, String body) throws Exception {
        return mockMvc.perform(post("/tasks").header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private ResultActions getAs(String token, String path) throws Exception {
        return mockMvc.perform(get(path).header(HttpHeaders.AUTHORIZATION, "Bearer " + token));
    }

    private ResultActions deleteAs(String token, String path) throws Exception {
        return mockMvc.perform(delete(path).header(HttpHeaders.AUTHORIZATION, "Bearer " + token));
    }

    private Map<String, Object> taskRow(long id) {
        return jdbcTemplate.queryForMap("SELECT id, owner_id, title, created_at FROM tasks WHERE id = ?", id);
    }

    private int countTasks() {
        return jdbcTemplate.queryForObject("SELECT COUNT(*) FROM tasks", Integer.class);
    }

    private List<String> titlesInDatabase() {
        return jdbcTemplate.queryForList("SELECT title FROM tasks ORDER BY id", String.class);
    }

    private static String json(Map<String, String> values) throws Exception {
        return MAPPER.writeValueAsString(values);
    }
}
