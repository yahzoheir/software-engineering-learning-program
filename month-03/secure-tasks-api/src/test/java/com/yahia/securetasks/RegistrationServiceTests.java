package com.yahia.securetasks;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.sql.SQLException;
import org.hibernate.exception.ConstraintViolationException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;

/** Unit tests for how database integrity violations are classified. */
class RegistrationServiceTests {

    private final UserRepository userRepository = mock(UserRepository.class);
    private final PasswordEncoder passwordEncoder = mock(PasswordEncoder.class);
    private final RegistrationService service = new RegistrationService(userRepository, passwordEncoder);
    private final RegistrationRequest request = new RegistrationRequest("alice", "demo-registration-password-1");

    @BeforeEach
    void stubCollaborators() {
        when(userRepository.existsByUsername("alice")).thenReturn(false);
        when(passwordEncoder.encode(any())).thenReturn("encoded");
    }

    @Test
    void usernameUniqueViolationIsReportedAsDuplicate() {
        when(userRepository.saveAndFlush(any())).thenThrow(violation("23505", "uk_users_username"));

        assertThatThrownBy(() -> service.register(request))
                .isInstanceOf(DuplicateUsernameException.class)
                .hasCauseInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void uniqueViolationOnAnotherConstraintIsNotReportedAsDuplicate() {
        DataIntegrityViolationException other = violation("23505", "uk_some_other_column");
        when(userRepository.saveAndFlush(any())).thenThrow(other);

        assertThatThrownBy(() -> service.register(request)).isSameAs(other);
    }

    @Test
    void checkConstraintViolationIsNotReportedAsDuplicate() {
        DataIntegrityViolationException other = violation("23514", "ck_users_role");
        when(userRepository.saveAndFlush(any())).thenThrow(other);

        assertThatThrownBy(() -> service.register(request)).isSameAs(other);
    }

    @Test
    void integrityViolationWithoutConstraintDetailsIsNotReportedAsDuplicate() {
        DataIntegrityViolationException other = new DataIntegrityViolationException("value too long");
        when(userRepository.saveAndFlush(any())).thenThrow(other);

        assertThatThrownBy(() -> service.register(request)).isSameAs(other);
    }

    @Test
    void savedAccountAlwaysReceivesUserRole() {
        when(userRepository.saveAndFlush(any())).thenAnswer(invocation -> invocation.getArgument(0));

        assertThat(service.register(request).role()).isEqualTo(Role.USER);
    }

    private static DataIntegrityViolationException violation(String sqlState, String constraintName) {
        SQLException sqlException = new SQLException("constraint violated", sqlState);
        return new DataIntegrityViolationException("could not execute statement",
                new ConstraintViolationException("could not execute statement", sqlException, constraintName));
    }
}
