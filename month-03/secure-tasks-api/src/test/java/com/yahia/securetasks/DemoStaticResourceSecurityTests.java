package com.yahia.securetasks;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;

/**
 * The Phase 5 demonstration page is served from classpath:/static/demo/ and must be reachable
 * without a bearer token, but the permit list in SecurityConfig names exactly those three files.
 * Nothing else under /demo/, no other HTTP method on those files, and no API endpoint should be
 * affected by that change.
 */
@SpringBootTest
@AutoConfigureMockMvc
class DemoStaticResourceSecurityTests {

    @Autowired
    private MockMvc mockMvc;

    @ParameterizedTest
    @ValueSource(strings = {"/demo/index.html", "/demo/app.js", "/demo/styles.css"})
    void demoStaticFilesAreServedWithoutAuthentication(String path) throws Exception {
        mockMvc.perform(get(path)).andExpect(status().isOk());
    }

    @Test
    void unlistedPathsUnderDemoAreNotPubliclyPermitted() throws Exception {
        // Not one of the three permitted files, and no token is sent: AuthorizationFilter
        // rejects it before the static resource handler ever runs.
        mockMvc.perform(get("/demo/")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/demo/other.txt")).andExpect(status().isUnauthorized());
    }

    @ParameterizedTest
    @ValueSource(strings = {"/demo/index.html", "/demo/app.js", "/demo/styles.css"})
    void nonGetMethodsOnDemoFilesAreNotPubliclyPermitted(String path) throws Exception {
        mockMvc.perform(post(path)).andExpect(status().isUnauthorized());
        mockMvc.perform(delete(path)).andExpect(status().isUnauthorized());
    }

    @Test
    void apiEndpointsStillRequireAuthentication() throws Exception {
        mockMvc.perform(get("/users/me")).andExpect(status().isUnauthorized())
                .andExpect(header().exists("WWW-Authenticate"));
        mockMvc.perform(get("/tasks")).andExpect(status().isUnauthorized());
    }
}
