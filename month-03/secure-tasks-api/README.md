# Secure Tasks API

A secure REST API built with Spring Boot as part of Month 3 of my Software Engineering Learning Program, focusing on web internals, authentication, authorization and backend security.

The project explores how modern web applications authenticate users, protect resources, persist data and communicate with browsers.

## Technologies

- Java 21
- Spring Boot
- Spring Security
- Spring Data JPA / Hibernate
- PostgreSQL
- Flyway
- Docker Compose
- Maven
- JUnit, MockMvc and Testcontainers
- HTML, CSS and JavaScript

## Features

- User registration with BCrypt password hashing.
- Stateless authentication using signed JWT access tokens.
- JWT signature, expiration, issuer and audience validation.
- Task creation, retrieval and deletion.
- Resource ownership enforcement preventing unauthorized cross-user access.
- Request validation and consistent HTTP error handling.
- Persistent storage with versioned database migrations.
- Browser interface for exploring authentication and HTTP communication through Chrome DevTools.

## Architecture

The application follows a layered architecture:

```text
Browser / API Client
        ↓
Spring Security Filters
        ↓
Controller
        ↓
Service
        ↓
Repository
        ↓
PostgreSQL
```

Controllers handle HTTP communication, services enforce business rules, and repositories manage database access.

Password authentication and JWT authentication use separate authentication mechanisms. Subsequent bearer-token authentication does not require password verification or an account lookup.

## API Endpoints

| Method | Endpoint | Authentication | Description |
|---|---|---|---|
| POST | `/auth/register` | Public | Register an account |
| POST | `/auth/login` | Public | Authenticate and receive a JWT |
| GET | `/users/me` | JWT | Retrieve authenticated identity |
| POST | `/tasks` | JWT | Create a task |
| GET | `/tasks` | JWT | List owned tasks |
| GET | `/tasks/{id}` | JWT | Retrieve an owned task |
| DELETE | `/tasks/{id}` | JWT | Delete an owned task |

## Security Design

- Passwords are hashed using BCrypt and never stored in plaintext.
- JWTs are signed using HS256, expire after 15 minutes and use an externally configured signing key.
- Resource ownership is derived exclusively from the authenticated identity, never from client-supplied ownership information.
- Database queries enforce ownership directly, including atomic owner-scoped deletion.
- Unauthorized access to another user's tasks returns 404 to avoid revealing resource existence.
- Sensitive logging paths are restricted and covered by regression tests.
- Browser access tokens are stored in memory rather than persistent browser storage.

## Testing

The project includes **360 passing automated tests** covering:

- Registration, authentication and input validation.
- JWT tampering, expiration and invalid claims.
- Resource ownership and cross-user access prevention.
- Database constraints and integration behavior.
- Sensitive-data exposure in tested logging configurations.
- Real HTTP server behavior and security regression cases.

Tests use isolated PostgreSQL instances through Testcontainers, without accessing the development database.

Run the test suite:

```bash
mvn test
```

## Running Locally

Prerequisites: Java 21+, Maven and Docker.

Create a local configuration file from the provided template:

```bash
cp .env.example .env
```

Configure a local database password and a randomly generated Base64 JWT signing key of at least 32 bytes.

Start PostgreSQL and the application:

```bash
docker compose up -d --wait
mvn spring-boot:run
```

API: http://localhost:8080

Browser demo: http://localhost:8080/demo/index.html

## Scope and Limitations

This is an educational backend project rather than a production-ready authentication platform.

Refresh tokens, token revocation, administrative permissions and advanced task-management features are intentionally outside its scope.

## Key Learning Outcomes

- Understanding authentication versus authorization.
- Implementing stateless JWT authentication with Spring Security.
- Enforcing security constraints at the application and database levels.
- Understanding browser token storage and HTTP communication.
- Identifying unexpected framework behavior through integration testing and independent code reviews.
- Evaluating security, maintainability and performance trade-offs.
