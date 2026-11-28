package com.yahia.securetasks;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.http.HttpHeaders;
import org.springframework.security.authentication.InsufficientAuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.util.StringUtils;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Answers every DPoP request with the same 401 as a request without credentials, before
 * Spring Security's DPoP filter can see it. This application does not support DPoP.
 *
 * <p>Why: in Spring Security 6.5, oauth2ResourceServer() always adds a DPoP
 * AuthenticationFilter, and it cannot be switched off. With an empty "DPoP" proof header its
 * converter throws IllegalArgumentException, which nothing handles, so any client could trigger
 * HTTP 500 on any endpoint without credentials. Its other responses advertise a "DPoP"
 * challenge, implying support that does not exist.
 *
 * <p>The match is identical to that filter's own DPoPRequestMatcher: the first Authorization
 * header starts with "DPoP", ignoring case. Every request it would handle is stopped here.
 */
final class RejectDPoPRequestFilter extends OncePerRequestFilter {

    private static final String DPOP_SCHEME = "DPoP";

    private final AuthenticationEntryPoint entryPoint;

    RejectDPoPRequestFilter(AuthenticationEntryPoint entryPoint) {
        this.entryPoint = entryPoint;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String authorization = request.getHeader(HttpHeaders.AUTHORIZATION);
        if (StringUtils.hasText(authorization) && StringUtils.startsWithIgnoreCase(authorization, DPOP_SCHEME)) {
            entryPoint.commence(request, response,
                    new InsufficientAuthenticationException("The DPoP authentication scheme is not supported"));
            return;
        }
        chain.doFilter(request, response);
    }
}
