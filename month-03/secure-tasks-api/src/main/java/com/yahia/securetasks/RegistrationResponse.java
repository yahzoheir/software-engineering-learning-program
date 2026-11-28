package com.yahia.securetasks;

public record RegistrationResponse(Long id, String username, Role role) {

    static RegistrationResponse from(User user) {
        return new RegistrationResponse(user.getId(), user.getUsername(), user.getRole());
    }
}
