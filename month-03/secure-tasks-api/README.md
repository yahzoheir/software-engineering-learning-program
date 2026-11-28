# Secure Tasks API - Month 3

A Spring Boot learning project for JWT authentication, authorization, password hashing and Spring Security internals.

## Current behavior

- `POST /auth/register` accepts `username` and `password` and returns 201 with `{id, username, role}`. Every public account gets role `USER`.
- Usernames: 3 to 32 characters, letters, digits, `.`, `_` and `-` only, stored in lowercase.
- Passwords: 15 to 64 characters and at most 72 bytes when UTF-8 encoded (the BCrypt input limit). Stored as a BCrypt hash, cost 10.
- Invalid input, malformed JSON and undeclared fields such as `role` return 400. Duplicate usernames, including case variants, return 409.
- `POST /auth/login` accepts `username` and `password` and returns 200 with `{accessToken, tokenType, expiresIn}`. The username is matched case-insensitively, like registration. The password is checked exactly as sent: never trimmed, and anything over 72 UTF-8 bytes returns 400 instead of being truncated.
- A wrong password and an unknown username return the same 401 response. Malformed or invalid login requests, including usernames with control or other non-printable characters, return 400. Token responses carry `Cache-Control: no-store`.
- Access tokens are HS256-signed JWTs valid for 15 minutes, with `sub` (database user ID), `iss` and `aud` (`secure-tasks-api`), `iat`, `exp` and `role`.
- `GET /users/me` requires `Authorization: Bearer <accessToken>` and returns 200 with `{id, role}`, taken from the validated token. It does not query the database.
- Every other endpoint requires a valid bearer token. Without one the response is 401 with `WWW-Authenticate: Bearer`. The API is stateless: it creates no sessions or cookies.

## Bearer token authentication

Incoming tokens are authenticated by Spring Security's OAuth2 Resource Server support: `BearerTokenAuthenticationFilter` reads the `Authorization` header, `JwtAuthenticationProvider` calls a `NimbusJwtDecoder`, and a `JwtAuthenticationConverter` builds the authentication. No custom cryptography is involved.

A token is accepted only if all of these hold:

- Signed with HS256 and the configured `JWT_SIGNING_KEY`. Every other `alg` is rejected, including `none`, `HS384`, `HS512` and `RS256`. The `typ` header, when present, must be `JWT`.
- `iss` is `secure-tasks-api` and `aud` contains `secure-tasks-api`.
- `exp` and `iat` are present. Clock skew is zero: the token is rejected from the second `exp` is reached, and while `nbf` (optional) is still in the future.
- `iat` is not in the future, `exp` is after `iat`, the lifetime is at most 15 minutes, and `nbf`, if present, lies between `iat` and `exp`.
- `sub` is a JSON string holding a positive database ID in canonical form (`"42"`, not `42`, `"042"` or `"-1"`).
- `role` is exactly `USER` or `ADMIN`: a single, case-sensitive string.
- There is no `cnf` (proof-of-possession) claim, with any value including `null`. This application never issues one.

Missing, malformed or wrongly typed claims all produce 401, never 500. `BearerAuthenticationServerTests` checks this against a real embedded server, where an escaping exception would show up as an actual 500.

After validation, `sub` becomes the authentication name and `role` becomes the single authority `ROLE_USER` or `ROLE_ADMIN`. Default `SCOPE_` authorities are not created.

Behavior worth knowing:

- Tokens are read from the `Authorization` header only. `access_token` query and form parameters are ignored. Other schemes (`Basic`, `Token`) are treated as no token at all.
- A bearer token is authenticated on every request that carries one, including the public `POST /auth/register` and `POST /auth/login`. An invalid or expired token is rejected with 401 there too, before the handler runs, even if the login credentials are correct. A valid token on those endpoints is harmless. Clients should not send a stale token when logging in.
- Rejections use the standard RFC 6750 challenge, for example `WWW-Authenticate: Bearer error="invalid_token", error_description="...", error_uri="..."`. The description is Spring Security's diagnostic text, such as `Signed JWT rejected: Invalid signature`, `Jwt expired at <time>` or `The role claim is not valid`. It never contains the token, the key or the claim value that failed. If the text contains characters RFC 6750 does not allow, Spring Security replaces it with `Invalid token`.
- DPoP is not supported. Any request whose `Authorization` header starts with `DPoP` (any case) gets the same 401 and plain `WWW-Authenticate: Bearer` challenge as a request without credentials, on every endpoint including the public ones. Spring Security 6.5 always adds its own DPoP filter, which returned 500 for an empty `DPoP` proof header and advertised a `DPoP` challenge. `RejectDPoPRequestFilter` answers those requests first, so that filter never runs.

### Two mechanisms, two authentication managers

| Mechanism | Used by | AuthenticationManager | Providers |
|---|---|---|---|
| Username and password | `LoginService` for `POST /auth/login`, called directly (not a filter) | The `authenticationManager` bean | `DaoAuthenticationProvider` with BCrypt and `AccountUserDetailsService` |
| Bearer JWT | `BearerTokenAuthenticationFilter` (the unused DPoP `AuthenticationFilter` is wired to it too) | A `ProviderManager` built in `SecurityConfig`, not a bean, no parent | `JwtAuthenticationProvider` only |

Bearer authentication never loads an account or checks a password, and a rejected token is never retried against the password provider. `AccountUserDetailsService` is deliberately not a bean. Before this phase it was one, and Spring Security built a second, global password-checking `AuthenticationManager` from it (the "Global AuthenticationManager configured with UserDetailsService bean" log line). The global manager now resolves to the login bean itself.

### Security filter chain

One chain, in this order: `DisableEncodeUrlFilter`, `WebAsyncManagerIntegrationFilter`, `SecurityContextHolderFilter`, `HeaderWriterFilter`, `RejectDPoPRequestFilter`, `BearerTokenAuthenticationFilter`, `AuthenticationFilter` (DPoP, added by Spring Security 6.5; it matches only `Authorization: DPoP` requests, which have already been answered, so it never runs), `RequestCacheAwareFilter`, `SecurityContextHolderAwareRequestFilter`, `AnonymousAuthenticationFilter`, `SessionManagementFilter`, `ExceptionTranslationFilter`, `AuthorizationFilter`. There is no CSRF, logout, form login or Basic filter. `SecurityFilterChainTests` pins this list.

For a request to `GET /users/me`:

1. `BearerTokenAuthenticationFilter` extracts the token. With no token, the request continues unauthenticated.
2. `JwtAuthenticationProvider` asks `NimbusJwtDecoder` to parse the token, check the algorithm and signature, and run the claim validators.
3. `JwtAuthenticationConverter` produces a `JwtAuthenticationToken` (name = `sub`, authority from `role`). It is stored in the `SecurityContextHolder` for this request only, and in a request attribute. Nothing goes into a session.
4. `AuthorizationFilter` requires an authenticated user. On failure, `ExceptionTranslationFilter` uses `BearerTokenAuthenticationEntryPoint` to send 401 with a bearer challenge.
5. If the token is rejected in step 2, the filter answers 401 `invalid_token` right away.
6. `SecurityContextHolderFilter` clears the context when the request ends.

### Limitations

- No revocation. A token stays valid until `exp` even if the account is deleted or its role changes. The role in `/users/me` is the role at login time.
- No refresh tokens. Clients log in again after 15 minutes.
- No role-based rules yet: `ROLE_USER` and `ROLE_ADMIN` reach the same endpoints.
- Zero clock skew suits this single-server setup. Multiple servers with drifting clocks would need a small tolerance.

## Logging and secrets

Redacted `toString()` methods are not enough on their own: some framework loggers print exception messages or entity fields that bypass them. `application.properties` holds these at INFO:

| Logger | What it prints when verbose |
|---|---|
| `org.springframework.web.servlet.mvc.method.annotation.ExceptionHandlerExceptionResolver` | Validation errors with `rejected value [...]`, and JSON parser errors quoting the request body |
| `org.springframework.web.method.HandlerMethod` | The same messages, plus exception-handler arguments at TRACE |
| `org.hibernate.internal.util.EntityPrinter` | Every field of a flushed entity, including `passwordHash` |

It also sets `spring.mvc.log-resolved-exception=false`, because that option logs resolved exceptions at WARN.

The cost is that these three loggers show no DEBUG or TRACE output. Their INFO, WARN and ERROR messages, and other loggers, are unaffected.

`SensitiveLoggingTests` checks for submitted passwords, the stored hash, the signing key, and issued, tampered or malformed bearer tokens with each of these raised: `org.springframework.web` at DEBUG and TRACE, `org.springframework.security` at TRACE, `org.springframework` at TRACE and the root logger at DEBUG.

Limitations. This is not protection against every logging configuration:

- Setting any logger in the table to DEBUG or TRACE by its exact name (properties, environment variable, command line, logging config file or a runtime logging endpoint) defeats its protection. So does `spring.mvc.log-resolved-exception=true` from a source that overrides `application.properties`.
- A custom `logback-spring.xml`, a different logging framework, a Java agent or a proxy that records request bodies is not covered.
- Root TRACE, and explicit TRACE or DEBUG on server, wire or persistence loggers (for example `org.apache.coyote`, `org.hibernate.orm.jdbc.bind`, the PostgreSQL driver), are untested and should be assumed to expose request data or hashes.
- A dependency upgrade can add or rename loggers. Re-run the tests after upgrades.
- Only the password, hash, key and token are protected. With Spring Web at DEBUG or TRACE, the submitted username is logged before validation, with control characters unescaped. A password typed into the username field would be logged, and a crafted username can forge extra log lines.

Do not enable DEBUG or TRACE logging where real credentials are in use.

## Prerequisites

- JDK 21 or newer and Maven 3.6.3+.
- Docker Desktop running. Tests start a disposable PostgreSQL container through Testcontainers, and local runs use Docker Compose.

## Tests

From this directory:

```sh
mvn test
```

Tests never touch the development database or the development signing key. They use a synthetic, public test-only key from `src/test/resources/config/application.properties`.

## Running locally

All commands run from this directory. Spring Boot reads `.env` relative to the working directory.

One-time setup: create the git-ignored `.env` file with a local-only database password and JWT signing key.

```sh
cp .env.example .env
```

Then replace both placeholders in `.env`, or generate the whole file instead of copying:

```sh
printf 'DB_USERNAME=securetasks\nDB_PASSWORD=%s\nJWT_SIGNING_KEY=%s\n' "$(openssl rand -hex 24)" "$(openssl rand -base64 32)" > .env
```

If `.env` already exists from an earlier phase, keep its database password (the PostgreSQL volume was initialized with it) and only add the signing key:

```sh
printf 'JWT_SIGNING_KEY=%s\n' "$(openssl rand -base64 32)" >> .env
```

`JWT_SIGNING_KEY` must be standard Base64 of at least 32 random bytes (256 bits). The application refuses to start if it is missing, not valid Base64, or shorter than 32 bytes. Never commit it, print it or reuse it elsewhere. A real `JWT_SIGNING_KEY` environment variable overrides `.env`.

Start PostgreSQL 17, which listens on 127.0.0.1:5432 only:

```sh
docker compose up -d --wait
```

Start the application on port 8080:

```sh
mvn spring-boot:run
```

Register and log in with a throwaway account:

```sh
curl -i -X POST localhost:8080/auth/register -H 'Content-Type: application/json' -d '{"username":"demo-user","password":"demo-password-not-real-1"}'
```

```sh
curl -i -X POST localhost:8080/auth/login -H 'Content-Type: application/json' -d '{"username":"demo-user","password":"demo-password-not-real-1"}'
```

Call the protected endpoint. The token goes into a shell variable instead of being printed:

```sh
TOKEN=$(curl -s -X POST localhost:8080/auth/login -H 'Content-Type: application/json' -d '{"username":"demo-user","password":"demo-password-not-real-1"}' | python3 -c 'import json,sys; print(json.load(sys.stdin)["accessToken"])')
```

```sh
curl -i localhost:8080/users/me -H "Authorization: Bearer $TOKEN"
```

Without the header, or with a changed token, the response is 401 with a `WWW-Authenticate: Bearer` challenge.

Stop the application with Ctrl+C, then stop PostgreSQL. Data is kept in the `secure-tasks-pgdata` volume:

```sh
docker compose stop
```

Remove the container and delete all local data:

```sh
docker compose down -v
```
