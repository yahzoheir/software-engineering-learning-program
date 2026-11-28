package com.yahia.securetasks;

/**
 * A validated access token names a user ID that has no account row (the account was deleted
 * after the token was issued). Raised when the tasks.owner_id foreign key rejects an insert.
 */
public class AccountNoLongerExistsException extends RuntimeException {

    public AccountNoLongerExistsException(Throwable cause) {
        super("The account for this access token no longer exists", cause);
    }
}
