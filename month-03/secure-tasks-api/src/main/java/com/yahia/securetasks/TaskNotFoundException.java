package com.yahia.securetasks;

/**
 * Thrown both when a task does not exist and when it belongs to another user. The two cases
 * are deliberately indistinguishable, and the message carries no ID or owner.
 */
public class TaskNotFoundException extends RuntimeException {

    public TaskNotFoundException() {
        super("Task not found");
    }
}
