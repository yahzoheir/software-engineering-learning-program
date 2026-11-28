package com.yahia.securetasks;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Service;

@Service
public class JwtTokenService {

    static final String ISSUER = "secure-tasks-api";
    static final String AUDIENCE = "secure-tasks-api";
    static final String ROLE_CLAIM = "role";
    static final Duration ACCESS_TOKEN_LIFETIME = Duration.ofMinutes(15);

    private final JwtEncoder jwtEncoder;

    public JwtTokenService(JwtEncoder jwtEncoder) {
        this.jwtEncoder = jwtEncoder;
    }

    /** Every claim comes from the authenticated, database-loaded account. */
    public TokenResponse issueAccessToken(AuthenticatedAccount account) {
        // JWT timestamps have one-second precision; truncating keeps exp - iat exactly 15 minutes.
        Instant issuedAt = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        JwsHeader header = JwsHeader.with(MacAlgorithm.HS256).type("JWT").build();
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer(ISSUER)
                .audience(List.of(AUDIENCE))
                .subject(account.getId().toString())
                .issuedAt(issuedAt)
                .expiresAt(issuedAt.plus(ACCESS_TOKEN_LIFETIME))
                .claim(ROLE_CLAIM, account.getRole().name())
                .build();
        String token = jwtEncoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
        return TokenResponse.bearer(token, ACCESS_TOKEN_LIFETIME.toSeconds());
    }
}
