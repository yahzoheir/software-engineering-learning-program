package com.yahia.securetasks;

import java.util.Locale;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

@Service
public class RegistrationService {

    static final String USERNAME_UNIQUE_CONSTRAINT = "uk_users_username";
    private static final String UNIQUE_VIOLATION_SQL_STATE = "23505";

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;

    public RegistrationService(UserRepository userRepository, PasswordEncoder passwordEncoder) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
    }

    public RegistrationResponse register(RegistrationRequest request) {
        String username = request.username().toLowerCase(Locale.ROOT);

        // Fast, friendly path. Not a guarantee: a concurrent request can pass this check too.
        if (userRepository.existsByUsername(username)) {
            throw new DuplicateUsernameException(username);
        }

        User user = new User(username, passwordEncoder.encode(request.password()), Role.USER);
        try {
            return RegistrationResponse.from(userRepository.saveAndFlush(user));
        } catch (DataIntegrityViolationException e) {
            // The database unique constraint is the real guarantee.
            if (violatesUsernameUniqueness(e)) {
                throw new DuplicateUsernameException(username, e);
            }
            throw e;
        }
    }

    static boolean violatesUsernameUniqueness(DataIntegrityViolationException e) {
        for (Throwable cause = e; cause != null; cause = cause.getCause()) {
            if (cause instanceof ConstraintViolationException violation
                    && UNIQUE_VIOLATION_SQL_STATE.equals(violation.getSQLState())
                    && USERNAME_UNIQUE_CONSTRAINT.equalsIgnoreCase(violation.getConstraintName())) {
                return true;
            }
        }
        return false;
    }
}
