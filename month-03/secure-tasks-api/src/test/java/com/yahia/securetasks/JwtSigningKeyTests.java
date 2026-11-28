package com.yahia.securetasks;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.stream.Stream;
import javax.crypto.SecretKey;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.security.oauth2.jwt.JwtEncoder;

class JwtSigningKeyTests {

    private final ApplicationContextRunner contextRunner =
            new ApplicationContextRunner().withUserConfiguration(JwtConfig.class);

    @Test
    void validKeyOf32BytesIsAccepted() {
        SecretKey key = JwtSigningKey.fromBase64(TestJwtKeys.SIGNING_KEY_BASE64);

        assertThat(key.getAlgorithm()).isEqualTo("HmacSHA256");
        assertThat(key.getEncoded()).hasSize(32);
    }

    @Test
    void longerKeyIsAccepted() {
        String key64 = Base64.getEncoder().encodeToString(new byte[64]);

        assertThat(JwtSigningKey.fromBase64(key64).getEncoded()).hasSize(64);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("invalidKeys")
    void invalidKeyIsRejectedWithoutRevealingIt(String description, String configured, String expectedMessage) {
        IllegalStateException rejection = catchThrowableOfType(IllegalStateException.class,
                () -> JwtSigningKey.fromBase64(configured));

        assertThat(rejection).isNotNull();
        assertThat(rejection.getMessage()).contains(expectedMessage);
        assertThat(rejection.getCause()).isNull();
        if (configured != null && !configured.isBlank()) {
            assertThat(rejection.getMessage()).doesNotContain(configured);
        }
    }

    static Stream<Arguments> invalidKeys() {
        return Stream.of(
                Arguments.of("missing", null, "missing"),
                Arguments.of("empty", "", "missing"),
                Arguments.of("blank", "   ", "missing"),
                Arguments.of("not Base64", "replace-with-output-of-openssl-rand-base64-32", "not valid Base64"),
                Arguments.of("Base64 with whitespace", TestJwtKeys.SIGNING_KEY_BASE64 + " ", "not valid Base64"),
                Arguments.of("31 bytes", Base64.getEncoder().encodeToString(new byte[31]), "too weak"),
                Arguments.of("16 bytes", Base64.getEncoder().encodeToString(new byte[16]), "too weak"));
    }

    @Test
    void envExamplePlaceholderCannotBeUsedAsAKey() throws Exception {
        String placeholder = Files.readAllLines(Path.of(".env.example")).stream()
                .filter(line -> line.startsWith("JWT_SIGNING_KEY="))
                .map(line -> line.substring("JWT_SIGNING_KEY=".length()))
                .findFirst().orElseThrow();

        assertThat(catchThrowableOfType(IllegalStateException.class,
                () -> JwtSigningKey.fromBase64(placeholder))).isNotNull();
    }

    @Test
    void contextStartsWithValidKey() {
        contextRunner.withPropertyValues("security.jwt.signing-key=" + TestJwtKeys.SIGNING_KEY_BASE64)
                .run(context -> assertThat(context).hasNotFailed().hasSingleBean(JwtEncoder.class));
    }

    @Test
    void contextFailsWhenKeyIsMissing() {
        contextRunner.run(context -> assertThat(context).hasFailed()
                .getFailure().rootCause().isInstanceOf(IllegalStateException.class).hasMessageContaining("missing"));
    }

    @Test
    void contextFailsWhenKeyIsMalformed() {
        contextRunner.withPropertyValues("security.jwt.signing-key=not*base64*at*all")
                .run(context -> assertThat(context).hasFailed()
                        .getFailure().rootCause().hasMessageContaining("not valid Base64")
                        .hasMessageNotContaining("not*base64*at*all"));
    }

    @Test
    void contextFailsWhenKeyIsTooShort() {
        String shortKey = Base64.getEncoder().encodeToString("short-test-key".getBytes());
        contextRunner.withPropertyValues("security.jwt.signing-key=" + shortKey)
                .run(context -> assertThat(context).hasFailed()
                        .getFailure().rootCause().hasMessageContaining("too weak")
                        .hasMessageNotContaining(shortKey));
    }
}
