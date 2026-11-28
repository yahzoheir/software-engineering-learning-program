package com.yahia.securetasks;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.authentication.InternalAuthenticationServiceException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

/**
 * Error responses never echo submitted values: only field names and constraint messages
 * are returned, so passwords cannot leak through validation errors.
 */
@RestControllerAdvice
public class ApiExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

    @ExceptionHandler(MethodArgumentNotValidException.class)
    ProblemDetail handleValidationFailure(MethodArgumentNotValidException ex) {
        Map<String, List<String>> errors = new TreeMap<>();
        for (FieldError fieldError : ex.getBindingResult().getFieldErrors()) {
            errors.computeIfAbsent(fieldError.getField(), field -> new ArrayList<>())
                    .add(fieldError.getDefaultMessage());
        }
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.BAD_REQUEST, "Request validation failed.");
        problem.setTitle("Invalid request");
        problem.setProperty("errors", errors);
        return problem;
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    ProblemDetail handleUnreadableBody(HttpMessageNotReadableException ex) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST,
                "Request body is missing, malformed or contains unrecognized fields.");
        problem.setTitle("Invalid request");
        return problem;
    }

    @ExceptionHandler(DuplicateUsernameException.class)
    ProblemDetail handleDuplicateUsername(DuplicateUsernameException ex) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.CONFLICT, "Username is already taken.");
        problem.setTitle("Duplicate username");
        return problem;
    }

    /**
     * One response for every rejected login: a wrong password and an unknown account are
     * indistinguishable. DaoAuthenticationProvider already reports both as BadCredentialsException.
     */
    @ExceptionHandler(AuthenticationException.class)
    ProblemDetail handleAuthenticationFailure(AuthenticationException ex) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.UNAUTHORIZED, "Invalid username or password.");
        problem.setTitle("Authentication failed");
        return problem;
    }

    /**
     * The account lookup itself failed (for example, the database is unavailable). That is a
     * server error, not a credential problem, so it must not be reported as 401.
     */
    @ExceptionHandler(InternalAuthenticationServiceException.class)
    ProblemDetail handleAuthenticationServiceFailure(InternalAuthenticationServiceException ex) {
        log.error("Authentication could not be completed", ex);
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.INTERNAL_SERVER_ERROR, "Authentication could not be completed.");
        problem.setTitle("Internal error");
        return problem;
    }

    /** A path ID that is not a valid 64-bit integer. The rejected value is not echoed. */
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    ProblemDetail handleTypeMismatch(MethodArgumentTypeMismatchException ex) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.BAD_REQUEST, "Request path contains an invalid value.");
        problem.setTitle("Invalid request");
        return problem;
    }

    /** One response for a task that does not exist and a task owned by someone else. */
    @ExceptionHandler(TaskNotFoundException.class)
    ProblemDetail handleTaskNotFound(TaskNotFoundException ex) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, "Task not found.");
        problem.setTitle("Not found");
        return problem;
    }

    /**
     * The token was valid, but its account has been deleted since it was issued. Treated like a
     * revoked token (RFC 6750 "invalid_token"): the client must authenticate again, which will
     * fail for a deleted account. Only task creation can detect this, through the foreign key.
     */
    @ExceptionHandler(AccountNoLongerExistsException.class)
    ResponseEntity<ProblemDetail> handleAccountNoLongerExists(AccountNoLongerExistsException ex) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.UNAUTHORIZED, "The account for this access token no longer exists.");
        problem.setTitle("Authentication failed");
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                .header(HttpHeaders.WWW_AUTHENTICATE,
                        "Bearer error=\"invalid_token\", error_description=\"The account no longer exists\"")
                .body(problem);
    }
}
