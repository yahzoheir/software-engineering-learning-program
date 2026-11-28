package com.yahia.securetasks;

import java.util.Collection;
import java.util.List;
import org.springframework.security.core.CredentialsContainer;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;

/**
 * The server-side view of an account that Spring Security authenticates. It carries the
 * immutable database ID and role so that token claims come from the database, never from
 * the request. ProviderManager calls {@link #eraseCredentials()} after a successful
 * authentication, so the hash does not outlive the password check.
 */
public final class AuthenticatedAccount implements UserDetails, CredentialsContainer {

    private final Long id;
    private final String username;
    private final Role role;
    private String passwordHash;

    private AuthenticatedAccount(Long id, String username, String passwordHash, Role role) {
        this.id = id;
        this.username = username;
        this.passwordHash = passwordHash;
        this.role = role;
    }

    static AuthenticatedAccount from(User user) {
        return new AuthenticatedAccount(user.getId(), user.getUsername(), user.getPasswordHash(), user.getRole());
    }

    public Long getId() {
        return id;
    }

    public Role getRole() {
        return role;
    }

    @Override
    public String getUsername() {
        return username;
    }

    @Override
    public String getPassword() {
        return passwordHash;
    }

    @Override
    public Collection<? extends GrantedAuthority> getAuthorities() {
        return List.of(new SimpleGrantedAuthority("ROLE_" + role.name()));
    }

    @Override
    public void eraseCredentials() {
        passwordHash = null;
    }

    @Override
    public String toString() {
        return "AuthenticatedAccount[id=" + id + ", username=" + username + ", role=" + role
                + ", password=<redacted>]";
    }
}
