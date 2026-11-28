package com.yahia.securetasks;

import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;

/**
 * Loads accounts from PostgreSQL for DaoAuthenticationProvider. Password verification is
 * left entirely to the provider and the configured BCrypt PasswordEncoder.
 */
@Service
public class AccountUserDetailsService implements UserDetailsService {

    private final UserRepository userRepository;

    public AccountUserDetailsService(UserRepository userRepository) {
        this.userRepository = userRepository;
    }

    @Override
    public UserDetails loadUserByUsername(String username) {
        // DaoAuthenticationProvider hides this exception behind a generic BadCredentialsException.
        return userRepository.findByUsername(Usernames.normalize(username))
                .map(AuthenticatedAccount::from)
                .orElseThrow(() -> new UsernameNotFoundException("Account not found"));
    }
}
