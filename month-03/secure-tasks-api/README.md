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
- Every other endpoint returns 401. Issued tokens are not accepted on requests yet: that arrives in Phase 3. The API is stateless: it creates no sessions or cookies.

## Logging and secrets

Redacted `toString()` methods are not enough on their own: some framework loggers print exception messages or entity fields that bypass them. `application.properties` holds these at INFO:

| Logger | What it prints when verbose |
|---|---|
| `org.springframework.web.servlet.mvc.method.annotation.ExceptionHandlerExceptionResolver` | Validation errors with `rejected value [...]`, and JSON parser errors quoting the request body |
| `org.springframework.web.method.HandlerMethod` | The same messages, plus exception-handler arguments at TRACE |
| `org.hibernate.internal.util.EntityPrinter` | Every field of a flushed entity, including `passwordHash` |

It also sets `spring.mvc.log-resolved-exception=false`, because that option logs resolved exceptions at WARN.

The cost is that these three loggers show no DEBUG or TRACE output. Their INFO, WARN and ERROR messages, and other loggers, are unaffected.

`SensitiveLoggingTests` checks for submitted passwords, the stored hash, the signing key and issued tokens with each of these raised: `org.springframework.web` at DEBUG and TRACE, `org.springframework.security` at TRACE, `org.springframework` at TRACE and the root logger at DEBUG.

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

Stop the application with Ctrl+C, then stop PostgreSQL. Data is kept in the `secure-tasks-pgdata` volume:

```sh
docker compose stop
```

Remove the container and delete all local data:

```sh
docker compose down -v
```
