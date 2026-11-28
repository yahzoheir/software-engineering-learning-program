package com.yahia.securetasks;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * The only field a client may send. Any other property, such as "ownerId", "owner_id",
 * "role" or "id", is rejected with 400 by spring.jackson.deserialization.fail-on-unknown-properties.
 */
public record CreateTaskRequest(
        @NotBlank
        @Size(max = 200)
        // Rejects control and other non-printable code points; PostgreSQL cannot store NUL at all.
        @Pattern(regexp = "\\P{C}*", message = "must not contain control characters")
        String title) {
}
