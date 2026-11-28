package com.yahia.securetasks;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Login credentials. The password is passed to BCrypt exactly as received: it is never
 * trimmed, and input over BCrypt's 72-byte limit is rejected rather than truncated.
 */
public record LoginRequest(
        // Rejects every Unicode "Other" code point (control, format, surrogate, private-use,
        // unassigned) before any database access; PostgreSQL cannot even store NUL.
        @NotBlank
        @Size(max = 32)
        @Pattern(regexp = "\\P{C}*", message = "must not contain control characters")
        String username,

        // @NotEmpty rather than @NotBlank: whitespace is part of a password, not formatting.
        @NotEmpty
        @MaxUtf8Bytes(72)
        String password) {

    @Override
    public String toString() {
        return "LoginRequest[username=" + username + ", password=<redacted>]";
    }
}
