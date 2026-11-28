package com.yahia.securetasks;

import jakarta.servlet.DispatcherType;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.ProviderManager;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationProvider;
import org.springframework.security.oauth2.server.resource.web.BearerTokenAuthenticationEntryPoint;
import org.springframework.security.oauth2.server.resource.web.access.BearerTokenAccessDeniedHandler;
import org.springframework.security.oauth2.server.resource.web.authentication.BearerTokenAuthenticationFilter;
import org.springframework.security.web.SecurityFilterChain;

/**
 * Two authentication mechanisms, each with its own AuthenticationManager and no fallback
 * between them:
 * <ul>
 *   <li>Login: the {@code authenticationManager} bean (DaoAuthenticationProvider, BCrypt),
 *       called directly by LoginService for POST /auth/login. It is not part of the filter chain.</li>
 *   <li>Bearer tokens: a ProviderManager holding only JwtAuthenticationProvider, used by
 *       BearerTokenAuthenticationFilter. It has no parent, so a rejected token is never
 *       retried against the password provider, and it never loads an account or checks a password.</li>
 * </ul>
 */
@Configuration
public class SecurityConfig {

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http, JwtDecoder jwtDecoder) throws Exception {
        AuthenticationManager bearerTokenAuthenticationManager = bearerTokenAuthenticationManager(jwtDecoder);
        // 401 with "WWW-Authenticate: Bearer" (plus error="invalid_token" when a token was
        // rejected), and 403 with error="insufficient_scope" once role-based rules exist.
        BearerTokenAuthenticationEntryPoint entryPoint = new BearerTokenAuthenticationEntryPoint();
        BearerTokenAccessDeniedHandler accessDeniedHandler = new BearerTokenAccessDeniedHandler();
        http
                // CSRF protection is disabled because the browser never sends credentials on its own:
                // - no session or authentication cookie is ever issued (stateless, no form login),
                // - HTTP Basic is disabled, so the browser cannot replay cached Basic credentials,
                // - access tokens are returned in the response body and must be sent explicitly in
                //   the Authorization header, which a cross-site page cannot make the browser attach.
                // Login itself is not a CSRF target: a forged login request cannot read the token.
                // Revisit this decision if cookie-based authentication is ever introduced.
                .csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .httpBasic(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                // There is no server-side session to end. Without this, the default LogoutFilter
                // answers /logout with a redirect before the authorization rules run.
                .logout(AbstractHttpConfigurer::disable)
                // The chain's only AuthenticationManager. Without this, HttpSecurity would build a
                // local one whose parent is the global (login) manager.
                .authenticationManager(bearerTokenAuthenticationManager)
                // Tokens are read from the Authorization header only (the default): access_token
                // query and form parameters are ignored. A bearer token is authenticated on every
                // request where one is sent, including the public endpoints below, so an invalid
                // token is rejected with 401 even on POST /auth/login and POST /auth/register.
                .oauth2ResourceServer(oauth2 -> oauth2
                        .authenticationEntryPoint(entryPoint)
                        .accessDeniedHandler(accessDeniedHandler)
                        .jwt(jwt -> jwt.authenticationManager(bearerTokenAuthenticationManager)))
                // DPoP is not supported. Spring Security 6.5 still adds its DPoP filter, which can
                // return 500 for a malformed request, so DPoP requests are answered here first.
                .addFilterBefore(new RejectDPoPRequestFilter(entryPoint), BearerTokenAuthenticationFilter.class)
                // Also used when no token was sent at all.
                .exceptionHandling(exceptions -> exceptions
                        .authenticationEntryPoint(entryPoint)
                        .accessDeniedHandler(accessDeniedHandler))
                .authorizeHttpRequests(authorize -> authorize
                        .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                        .requestMatchers(HttpMethod.POST, "/auth/register", "/auth/login").permitAll()
                        // The static demonstration page (Phase 5): exactly the three files it
                        // ships, nothing else under /demo/, and GET only. It calls the API
                        // endpoints above like any other same-origin client; nothing here
                        // changes how those endpoints are authenticated or authorized.
                        .requestMatchers(HttpMethod.GET, "/demo/index.html", "/demo/app.js", "/demo/styles.css")
                        .permitAll()
                        .anyRequest().authenticated());
        return http.build();
    }

    /** Deliberately not a bean: a second AuthenticationManager bean would make injection ambiguous. */
    static AuthenticationManager bearerTokenAuthenticationManager(JwtDecoder jwtDecoder) {
        JwtAuthenticationProvider provider = new JwtAuthenticationProvider(jwtDecoder);
        provider.setJwtAuthenticationConverter(JwtConfig.jwtAuthenticationConverter());
        return new ProviderManager(provider);
    }

    @Bean
    PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder(10);
    }

    /**
     * Used by the login endpoint. DaoAuthenticationProvider loads the account, verifies the
     * password with the BCrypt encoder, reports unknown accounts as bad credentials, and spends
     * a comparable BCrypt check on unknown accounts to reduce the timing difference.
     * ProviderManager erases credentials from the result after a successful authentication.
     *
     * <p>Because this bean exists and no UserDetailsService bean does, Spring Security's global
     * AuthenticationManager resolves to this same instance instead of building a second one.
     */
    @Bean
    AuthenticationManager authenticationManager(UserRepository userRepository, PasswordEncoder passwordEncoder) {
        DaoAuthenticationProvider provider = new DaoAuthenticationProvider(new AccountUserDetailsService(userRepository));
        provider.setPasswordEncoder(passwordEncoder);
        return new ProviderManager(provider);
    }
}
