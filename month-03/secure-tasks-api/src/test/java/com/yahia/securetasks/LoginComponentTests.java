package com.yahia.securetasks;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

/** Unit tests: string representations and the BCrypt input limit. */
class LoginComponentTests {

    private static final String DEMO_PASSWORD = "demo-component-password-1";

    private final Validator validator = Validation.buildDefaultValidatorFactory().getValidator();

    @Test
    void loginRequestToStringRedactsPassword() {
        assertThat(new LoginRequest("alice", DEMO_PASSWORD).toString())
                .contains("alice")
                .doesNotContain(DEMO_PASSWORD)
                .contains("<redacted>");
    }

    @Test
    void tokenResponseToStringRedactsToken() {
        String token = "header.payload.signature";
        assertThat(TokenResponse.bearer(token, 900).toString()).doesNotContain(token).contains("<redacted>");
    }

    @Test
    void authenticatedAccountToStringRedactsHash() {
        String hash = new BCryptPasswordEncoder(4).encode(DEMO_PASSWORD);
        AuthenticatedAccount account = AuthenticatedAccount.from(new User("alice", hash, Role.USER));

        assertThat(account.toString()).doesNotContain(hash).doesNotContain("$2a$").contains("<redacted>");
    }

    @Test
    void jwtPropertiesToStringRedactsKey() {
        assertThat(new JwtProperties(TestJwtKeys.SIGNING_KEY_BASE64).toString())
                .doesNotContain(TestJwtKeys.SIGNING_KEY_BASE64);
    }

    @Test
    void authenticatedAccountCarriesRoleAuthority() {
        AuthenticatedAccount account = AuthenticatedAccount.from(new User("alice", "hash", Role.USER));

        assertThat(account.getAuthorities()).extracting(Object::toString).containsExactly("ROLE_USER");
    }

    /**
     * Documents why the login DTO limits passwords to 72 bytes: the installed BCrypt
     * implementation rejects long input when hashing, but when matching it silently compares
     * only the first 72 bytes, so a longer password would be accepted.
     */
    @Test
    void bcryptMatchIgnoresBytesBeyond72SoLoginMustRejectThem() {
        BCryptPasswordEncoder encoder = new BCryptPasswordEncoder(4);
        String exactly72 = "a".repeat(72);
        String hash = encoder.encode(exactly72);

        assertThat(encoder.matches(exactly72 + "extra", hash)).as("library truncation").isTrue();
        assertThat(validator.validate(new LoginRequest("alice", exactly72 + "extra"))).isNotEmpty();
        assertThat(validator.validate(new LoginRequest("alice", exactly72))).isEmpty();
    }

    @Test
    void loginRequestAllowsWhitespaceInsidePasswords() {
        assertThat(validator.validate(new LoginRequest("alice", "   "))).isEmpty();
    }
}
