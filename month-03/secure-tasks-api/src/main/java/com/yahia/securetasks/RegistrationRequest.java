package com.yahia.securetasks;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record RegistrationRequest(
        @NotBlank
        @Size(min = 3, max = 32)
        @Pattern(regexp = "^[A-Za-z0-9._-]+$",
                message = "may contain only letters, digits, '.', '_' and '-'")
        String username,

        @NotBlank
        @Size(min = 15, max = 64)
        @MaxUtf8Bytes(72)
        String password) {

    @Override
    public String toString() {
        return "RegistrationRequest[username=" + username + ", password=<redacted>]";
    }
}
