package com.yahia.securetasks;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

/**
 * Runs against a real embedded Tomcat on a random port and sends raw HTTP/1.1 bytes, so the
 * exact status the client receives is checked, including for exceptions that escape the filter
 * chain (MockMvc rethrows those instead of producing a 500). Headers such as an empty
 * "DPoP:" line are written exactly as given.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class BearerAuthenticationServerTests {

    private static final long USER_ID = 4242;
    private static final String LOGIN_BODY = "{\"username\":\"nobody\",\"password\":\"synthetic-not-real-0000\"}";

    @LocalServerPort
    private int port;

    @Test
    void validBearerTokenIsAcceptedOverRealHttp() throws Exception {
        Response response = send("GET", "/users/me", List.of(bearer(validToken())), null);

        assertThat(response.status()).isEqualTo(200);
        assertThat(response.body()).contains("\"id\":" + USER_ID).contains("\"role\":\"USER\"");
    }

    // ---- DPoP: not supported, and must never cause a 500 ----------------------------------

    @Test
    void dpopWithEmptyProofHeaderIsRejectedWith401OnProtectedAndPublicEndpoints() throws Exception {
        for (String token : List.of("junk", validToken())) {
            List<String> headers = List.of("Authorization: DPoP " + token, "DPoP:");

            assertNoTokenChallenge(send("GET", "/users/me", headers, null));
            assertNoTokenChallenge(send("POST", "/auth/login", headers, LOGIN_BODY));
            assertNoTokenChallenge(send("POST", "/auth/register", headers, LOGIN_BODY));
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "Authorization: DPoP junk",
            "Authorization: DPoP junk|DPoP: not-a-proof",
            "Authorization: DPoP junk|DPoP: a.b.c",
            "Authorization: DPoP junk|DPoP: x|DPoP: y",
            "Authorization: DPoP",
            "Authorization: DPoP ",
            "Authorization: DPoP a b",
            "Authorization: dpop junk|DPoP:",
            "Authorization: DPOP junk|DPoP:",
            "Authorization: DPoPjunk|DPoP:",
            "Authorization: DPoP junk|Authorization: Bearer junk|DPoP:"})
    void anyDpopSchemeVariantIsRejectedWith401(String headerLines) throws Exception {
        assertNoTokenChallenge(send("GET", "/users/me", List.of(headerLines.split("\\|")), null));
    }

    @Test
    void dpopWithAValidAccessTokenDoesNotAuthenticate() throws Exception {
        Response response = send("GET", "/users/me",
                List.of("Authorization: DPoP " + validToken(), "DPoP: " + validToken()), null);

        assertNoTokenChallenge(response);
        assertThat(response.body()).doesNotContain("\"id\"");
    }

    // ---- cnf: never issued by this application, so always rejected ------------------------

    @ParameterizedTest
    @ValueSource(strings = {
            "\"x\"", "5", "true", "null", "[]", "[\"a\"]", "{}",
            "{\"x5t#S256\":5}", "{\"x5t#S256\":null}", "{\"x5t#S256\":\"abc\"}",
            "{\"jkt\":5}", "{\"jkt\":null}", "{\"jkt\":\"abc\"}", "{\"jkt\":\"\"}"})
    void anyConfirmationClaimIsRejectedWith401(String rawCnf) throws Exception {
        String token = TestTokens.hs256(TestTokens.withRawClaim(TestTokens.validClaims(USER_ID, "USER"), "cnf", rawCnf));

        Response response = send("GET", "/users/me", List.of(bearer(token)), null);

        assertThat(response.status()).as("cnf=%s", rawCnf).isEqualTo(401);
        assertThat(response.header("www-authenticate")).startsWith("Bearer error=\"invalid_token\"");
        assertThat(response.body()).doesNotContain(token);
    }

    // ---- Helpers --------------------------------------------------------------------------

    /** Same response as for a request without credentials: 401 and a plain bearer challenge. */
    private static void assertNoTokenChallenge(Response response) {
        assertThat(response.status()).isEqualTo(401);
        assertThat(response.header("www-authenticate")).isEqualTo("Bearer");
        assertThat(response.headers()).doesNotContainKey("set-cookie");
        assertThat(response.body()).doesNotContain("accessToken", "Exception", "\"id\"");
    }

    private static String validToken() {
        return TestTokens.hs256(TestTokens.validClaims(USER_ID, "USER"));
    }

    private static String bearer(String token) {
        return "Authorization: Bearer " + token;
    }

    private Response send(String method, String path, List<String> headerLines, String body) throws Exception {
        StringBuilder request = new StringBuilder()
                .append(method).append(' ').append(path).append(" HTTP/1.1\r\n")
                .append("Host: localhost:").append(port).append("\r\n")
                .append("Connection: close\r\n");
        headerLines.forEach(line -> request.append(line).append("\r\n"));
        byte[] payload = body == null ? new byte[0] : body.getBytes(StandardCharsets.UTF_8);
        if (body != null) {
            request.append("Content-Type: application/json\r\n");
        }
        request.append("Content-Length: ").append(payload.length).append("\r\n\r\n");

        try (Socket socket = new Socket("localhost", port)) {
            socket.setSoTimeout(15_000);
            OutputStream out = socket.getOutputStream();
            out.write(request.toString().getBytes(StandardCharsets.ISO_8859_1));
            out.write(payload);
            out.flush();
            InputStream in = socket.getInputStream();
            ByteArrayOutputStream received = new ByteArrayOutputStream();
            in.transferTo(received);
            return Response.parse(received.toString(StandardCharsets.UTF_8));
        }
    }

    private record Response(int status, Map<String, List<String>> headers, String body) {

        static Response parse(String raw) {
            int split = raw.indexOf("\r\n\r\n");
            String[] head = raw.substring(0, split).split("\r\n");
            Map<String, List<String>> headers = new LinkedHashMap<>();
            for (int i = 1; i < head.length; i++) {
                int colon = head[i].indexOf(':');
                headers.computeIfAbsent(head[i].substring(0, colon).trim().toLowerCase(Locale.ROOT), k -> new ArrayList<>())
                        .add(head[i].substring(colon + 1).trim());
            }
            return new Response(Integer.parseInt(head[0].split(" ")[1]), headers, raw.substring(split + 4));
        }

        String header(String name) {
            List<String> values = headers.get(name);
            return values == null ? null : String.join(", ", values);
        }
    }
}
