package com.yahia.securetasks;

import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/users")
public class UserController {

    /**
     * Identity comes entirely from the validated access token: no database query is made. A
     * token stays usable until it expires even if the account is changed or deleted meanwhile.
     */
    @GetMapping("/me")
    public CurrentUserResponse me(JwtAuthenticationToken authentication) {
        return CurrentUserResponse.from(authentication);
    }
}
