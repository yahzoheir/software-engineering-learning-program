package com.yahia.securetasks;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

/**
 * Distinguishes the two duplicate-detection paths:
 * the application pre-check (no database write attempted) and the PostgreSQL
 * unique constraint (both requests passed the pre-check and raced to INSERT).
 */
@SpringBootTest
class ConcurrentRegistrationTests {

    private static final String DEMO_PASSWORD = "demo-registration-password-1";

    @MockitoSpyBean
    private UserRepository userRepository;

    @Autowired
    private RegistrationService registrationService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    void deleteUsers() {
        jdbcTemplate.update("DELETE FROM users");
    }

    @Test
    void sequentialDuplicateIsRejectedByApplicationPreCheck() {
        registrationService.register(new RegistrationRequest("alice", DEMO_PASSWORD));

        DuplicateUsernameException rejection = catchThrowableOfType(DuplicateUsernameException.class,
                () -> registrationService.register(new RegistrationRequest("alice", DEMO_PASSWORD)));

        assertThat(rejection).isNotNull();
        assertThat(rejection.getCause()).as("pre-check rejection has no database cause").isNull();
        verify(userRepository, times(1)).saveAndFlush(any());
        assertThat(countUsers("alice")).isEqualTo(1);
    }

    @Test
    void concurrentDuplicateIsRejectedByDatabaseUniqueConstraint() throws Exception {
        // Both threads run the real existence query, then wait for each other, so both
        // see "username free" before either inserts. Only the database can stop the second.
        CyclicBarrier bothCheckedBarrier = new CyclicBarrier(2);
        doAnswer(invocation -> {
            Boolean exists = jdbcTemplate.queryForObject(
                    "SELECT EXISTS (SELECT 1 FROM users WHERE username = ?)",
                    Boolean.class, invocation.getArgument(0, String.class));
            bothCheckedBarrier.await(10, TimeUnit.SECONDS);
            return exists;
        }).when(userRepository).existsByUsername(anyString());

        Callable<Object> attempt = () -> {
            try {
                return registrationService.register(new RegistrationRequest("racer", DEMO_PASSWORD));
            } catch (DuplicateUsernameException e) {
                return e;
            }
        };

        ExecutorService executor = Executors.newFixedThreadPool(2);
        List<Object> outcomes = new ArrayList<>();
        try {
            for (Future<Object> future : executor.invokeAll(List.of(attempt, attempt), 30, TimeUnit.SECONDS)) {
                outcomes.add(future.get());
            }
        } finally {
            executor.shutdownNow();
        }

        List<RegistrationResponse> successes = outcomes.stream()
                .filter(RegistrationResponse.class::isInstance).map(RegistrationResponse.class::cast).toList();
        List<DuplicateUsernameException> rejections = outcomes.stream()
                .filter(DuplicateUsernameException.class::isInstance).map(DuplicateUsernameException.class::cast)
                .toList();

        assertThat(successes).hasSize(1);
        assertThat(successes.getFirst().role()).isEqualTo(Role.USER);
        assertThat(rejections).hasSize(1);

        DuplicateUsernameException rejection = rejections.getFirst();
        assertThat(rejection.getCause())
                .as("rejection came from PostgreSQL, not the pre-check")
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThat(RegistrationService.violatesUsernameUniqueness(
                (DataIntegrityViolationException) rejection.getCause())).isTrue();

        verify(userRepository, times(2)).saveAndFlush(any());
        assertThat(countUsers("racer")).isEqualTo(1);
    }

    private int countUsers(String username) {
        return jdbcTemplate.queryForObject("SELECT COUNT(*) FROM users WHERE username = ?", Integer.class, username);
    }
}
