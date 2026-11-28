package com.yahia.securetasks;

import java.time.Instant;

/** The owner is not included: every task a client can see is its own. */
public record TaskResponse(Long id, String title, Instant createdAt) {

    static TaskResponse from(Task task) {
        return new TaskResponse(task.getId(), task.getTitle(), task.getCreatedAt());
    }
}
