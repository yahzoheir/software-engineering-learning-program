package com.yahia.securetasks;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

class PasswordHashingTests {

    private static final String DEMO_PASSWORD = "demo-password-not-real-123";
    private static final Pattern BCRYPT_FORMAT =
            Pattern.compile("^\\$(2[aby])\\$(\\d{2})\\$([./A-Za-z0-9]{22})([./A-Za-z0-9]{31})$");

    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder(10);

    @Test
    void encodedValueDiffersFromPlaintext() {
        assertThat(encoder.encode(DEMO_PASSWORD)).isNotEqualTo(DEMO_PASSWORD);
    }

    @Test
    void samePasswordEncodedTwiceProducesDifferentHashes() {
        String first = encoder.encode(DEMO_PASSWORD);
        String second = encoder.encode(DEMO_PASSWORD);

        assertThat(first).isNotEqualTo(second);
    }

    @Test
    void bothHashesMatchOriginalPassword() {
        String first = encoder.encode(DEMO_PASSWORD);
        String second = encoder.encode(DEMO_PASSWORD);

        assertThat(encoder.matches(DEMO_PASSWORD, first)).isTrue();
        assertThat(encoder.matches(DEMO_PASSWORD, second)).isTrue();
    }

    @Test
    void incorrectPasswordFailsVerification() {
        String hash = encoder.encode(DEMO_PASSWORD);

        assertThat(encoder.matches("wrong-demo-password", hash)).isFalse();
    }

    @Test
    void hashContainsVersionCostSaltAndDigest() {
        String hash = encoder.encode(DEMO_PASSWORD);
        Matcher m = BCRYPT_FORMAT.matcher(hash);

        assertThat(m.matches()).isTrue();
        assertThat(hash).hasSize(60);
        assertThat(m.group(1)).isEqualTo("2a");
        assertThat(m.group(2)).isEqualTo("10");
        assertThat(m.group(3)).hasSize(22);
        assertThat(m.group(4)).hasSize(31);
    }

    @Test
    void printSampleHashes() {
        for (int i = 1; i <= 2; i++) {
            String hash = encoder.encode(DEMO_PASSWORD);
            Matcher m = BCRYPT_FORMAT.matcher(hash);
            assertThat(m.matches()).isTrue();
            System.out.println("Sample hash " + i + ": " + hash);
            System.out.println("  version=$" + m.group(1) + "$  cost=" + m.group(2)
                    + "  salt(22)=" + m.group(3) + "  digest(31)=" + m.group(4));
        }
    }

    @Test
    void illustrativeTimingByCostFactor() {
        int warmups = 3;
        int samples = 10;
        for (int cost = 10; cost <= 12; cost++) {
            BCryptPasswordEncoder e = new BCryptPasswordEncoder(cost);
            for (int i = 0; i < warmups; i++) {
                e.encode(DEMO_PASSWORD);
            }
            long[] nanos = new long[samples];
            for (int i = 0; i < samples; i++) {
                long start = System.nanoTime();
                e.encode(DEMO_PASSWORD);
                nanos[i] = System.nanoTime() - start;
            }
            java.util.Arrays.sort(nanos);
            double median = (nanos[samples / 2 - 1] + nanos[samples / 2]) / 2.0 / 1_000_000;
            System.out.printf("Timing cost=%d: min=%.1f ms, median=%.1f ms, max=%.1f ms (n=%d, warmup=%d)%n",
                    cost, nanos[0] / 1_000_000.0, median, nanos[samples - 1] / 1_000_000.0, samples, warmups);
        }
    }
}
