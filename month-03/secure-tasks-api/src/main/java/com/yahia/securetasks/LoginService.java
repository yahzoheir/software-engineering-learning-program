package com.yahia.securetasks;

import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;

@Service
public class LoginService {

    private final AuthenticationManager authenticationManager;
    private final JwtTokenService jwtTokenService;

    public LoginService(AuthenticationManager authenticationManager, JwtTokenService jwtTokenService) {
        this.authenticationManager = authenticationManager;
        this.jwtTokenService = jwtTokenService;
    }

    /**
     * Throws an AuthenticationException (BadCredentialsException for a wrong password or an
     * unknown account) when the credentials are not accepted. The resulting Authentication is
     * not stored in the SecurityContext: the API is stateless and the token is the only output.
     */
    public TokenResponse login(LoginRequest request) {
        Authentication authentication = authenticationManager.authenticate(
                UsernamePasswordAuthenticationToken.unauthenticated(request.username(), request.password()));
        if (!(authentication.getPrincipal() instanceof AuthenticatedAccount account)) {
            throw new IllegalStateException("Unexpected principal type after authentication");
        }
        return jwtTokenService.issueAccessToken(account);
    }
}
