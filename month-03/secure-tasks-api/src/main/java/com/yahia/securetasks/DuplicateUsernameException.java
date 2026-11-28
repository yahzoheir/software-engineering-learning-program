package com.yahia.securetasks;

public class DuplicateUsernameException extends RuntimeException {

    public DuplicateUsernameException(String username) {
        super("Username is already taken: " + username);
    }

    public DuplicateUsernameException(String username, Throwable cause) {
        super("Username is already taken: " + username, cause);
    }
}
