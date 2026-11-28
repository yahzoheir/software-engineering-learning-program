package com.yahia.securetasks;

import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

/** The authenticated identity only: never the token, credentials or account data from the database. */
public record CurrentUserResponse(Long id, Role role) {

    /** Both values were checked by AccessTokenValidation before authentication succeeded. */
    static CurrentUserResponse from(JwtAuthenticationToken authentication) {
        return new CurrentUserResponse(
                Long.valueOf(authentication.getName()),
                Role.valueOf(authentication.getToken().getClaimAsString(JwtTokenService.ROLE_CLAIM)));
    }
}
