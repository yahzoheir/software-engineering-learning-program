# Secure Tasks API - Month 3

A Spring Boot learning project for JWT authentication, authorization, password hashing and Spring Security internals.

## Current behavior

- `POST /auth/register` accepts `username` and `password` and returns 201 with `{id, username, role}`. Every public account gets role `USER`.
- Usernames: 3 to 32 characters, letters, digits, `.`, `_` and `-` only, stored in lowercase.
- Passwords: 15 to 64 characters and at most 72 bytes when UTF-8 encoded (the BCrypt input limit). Stored as a BCrypt hash, cost 10.
- Invalid input, malformed JSON and undeclared fields such as `role` return 400. Duplicate usernames, including case variants, return 409.
- Every other endpoint returns 401 until authentication is implemented. The API is stateless: it creates no sessions or cookies.

## Prerequisites

- JDK 21 or newer and Maven 3.6.3+.
- Docker Desktop running. Tests start a disposable PostgreSQL container through Testcontainers, and local runs use Docker Compose.

## Tests

From this directory:

```sh
mvn test
```

Tests never touch the development database.

## Running locally

All commands run from this directory. Spring Boot reads `.env` relative to the working directory.

One-time setup: create the git-ignored `.env` file with a local-only password.

```sh
cp .env.example .env
```

Then edit `DB_PASSWORD` in `.env`, or generate one instead of copying:

```sh
printf 'DB_USERNAME=securetasks\nDB_PASSWORD=%s\n' "$(openssl rand -hex 24)" > .env
```

Start PostgreSQL 17, which listens on 127.0.0.1:5432 only:

```sh
docker compose up -d --wait
```

Start the application on port 8080:

```sh
mvn spring-boot:run
```

Stop the application with Ctrl+C, then stop PostgreSQL. Data is kept in the `secure-tasks-pgdata` volume:

```sh
docker compose stop
```

Remove the container and delete all local data:

```sh
docker compose down -v
```
