# Software Engineering Learning Program

This repository contains the practical work I complete throughout my software engineering learning program.

The goal is to apply the concepts I study through small system-design exercises, database design, and implementation work rather than keeping everything purely theoretical.

Each month is organized separately so the work can be reviewed and navigated easily.

---

## Quick Navigation

### Month 1: Library Management System

- [Requirements](./month-01/library-management-system/design/requirements.md)
- [Design Notes](./month-01/library-management-system/design/design-notes.md)
- [UML and Sequence Diagrams](./month-01/library-management-system/design/diagram.md)
- [Database Relationship Diagram](./month-01/library-management-system/database/er-diagram.md)
- [Database Schema](./month-01/library-management-system/database/schema.sql)
- [Example SQL Queries](./month-01/library-management-system/database/example-queries.sql)

### Month 2: Movie Rental System

- [README](./month-02/movie-rental-system/README.md)
- [Requirements](./month-02/movie-rental-system/docs/requirements.md)
- [Design Notes](./month-02/movie-rental-system/docs/design.md)
- [Testing Notes](./month-02/movie-rental-system/docs/testing.md)

### Month 2: Book Store REST API

- [README](./month-02/book-store-api/README.md)
- [Design Notes](./month-02/book-store-api/docs/design.md)
- [Testing Reports](./month-02/book-store-api/docs/testing.md)

### Month 3: Secure Tasks API

- [README](./month-03/secure-tasks-api/README.md)

---

## Month 1 - OOP, System Design, and Databases

For Month 1, I started by designing a Library Management System.

The focus of this work is applying concepts such as:

- classes and objects
- encapsulation
- abstraction
- inheritance and composition
- polymorphism
- SOLID principles
- interfaces
- service and repository responsibilities
- relational database design
- primary and foreign keys
- joins
- normalization
- indexing

I plan to use the feedback from this first system before moving on to the next design exercise.

---

## Library Management System

This project includes:

- system requirements
- design notes and reasoning
- UML class diagram
- borrowing sequence diagram
- database relationship diagram
- SQL schema
- indexing decisions
- example SQL queries

---

## Month 2: Unit Testing and TDD

For Month 2, I'm practicing test-driven development and unit testing in Java with JUnit 5, then applying those skills to a second system-design exercise (a Movie Rental System) and a separate Spring Boot REST API (a Book Store API).

The focus of this work is applying concepts such as:

- test-driven development (red, green, refactor)
- JUnit 5
- unit testing and edge cases
- input validation
- encapsulation
- Maven project setup

---

## Movie Rental System

[Open Movie Rental System](./month-02/movie-rental-system/README.md)

This project currently includes:

- system requirements
- design notes and reasoning
- Maven project configured with JUnit 5
- a `Movie` class with input validation and inventory tracking
- a `Customer` class with name validation and active-rental tracking
- a `Rental` class that tracks whether it has been returned
- a `RentalService` that registers customers, adds movies, and rents and returns movies
- rental rules such as the limit of 3 active rentals, with rejected operations leaving state unchanged
- 61 JUnit 5 tests, including in-memory integration tests of the rent and return workflow
- JaCoCo coverage reporting, with 100% line and branch coverage
- testing notes documenting the Red-Green-Refactor process

It is an in-memory Java application. It has no database, REST API, or user interface.

---

## Book Store REST API

[Open Book Store API](./month-02/book-store-api/README.md)

A separate Spring Boot (Java 21, Maven) project for learning REST APIs. It is independent of the Movie Rental System, and I used AI assistance to build it and to write its design and testing reports (see its README).

This project currently includes:

- `GET /books` and `GET /books/{id}` to list and look up books
- `POST /books` to create a book with a generated ID, returning 201
- `PUT /books/{id}` to replace an existing book
- `DELETE /books/{id}` to delete a book, returning 204
- input validation, with 400 for blank or missing title or author, missing or negative price, and malformed JSON, and 404 for missing books
- in-memory storage, so books disappear when the application restarts, and no database or authentication
- 26 MockMvc tests that start the full Spring context without opening a network port
- JaCoCo coverage reporting through `mvn clean verify`, with a 70% line coverage check: 94.74% line (36/38) and 100% branch (10/10) coverage
- design notes and testing reports documenting each checkpoint

---

## Month 3: Spring Security, JWT Authentication, and API Hardening

For Month 3, I'm building a Spring Boot REST API (a Secure Tasks API) that goes deeper into how authentication, authorization, and web security actually work underneath a framework, rather than treating them as configuration to copy.

The focus of this work is applying concepts such as:

- password hashing with BCrypt, never storing or logging plaintext passwords
- issuing and validating JWT access tokens (HS256, claims, expiry)
- Spring Security's filter chain, authentication managers, and resource-server support
- stateless, session-free authentication
- resource ownership enforcement at the repository and service layers
- PostgreSQL with Flyway-managed schema migrations
- integration testing against a real database with Testcontainers
- not leaking secrets through logging or error responses

---

## Secure Tasks API

[Open Secure Tasks API](./month-03/secure-tasks-api/README.md)

A Spring Boot (Java 21, Maven, PostgreSQL) learning project for JWT authentication, authorization, password hashing, and Spring Security internals.

This project currently includes:

- `POST /auth/register` and `POST /auth/login`, with BCrypt-hashed passwords and case-insensitive, validated usernames
- HS256-signed JWT access tokens (15-minute lifetime) carrying the user ID and role, validated through Spring Security's OAuth2 resource-server support
- `GET /users/me` returning the authenticated identity straight from the validated token, with no database lookup
- `POST /tasks`, `GET /tasks`, `GET /tasks/{id}`, and `DELETE /tasks/{id}`, scoped to the caller's own tasks at the repository query level so ownership cannot be bypassed
- a hardened Spring Security filter chain: no sessions, no CSRF surface, no DPoP, and a pinned filter list checked by a dedicated test
- careful handling of logging and error responses so passwords, hashes, signing keys, and tokens are never exposed
- PostgreSQL with Flyway migrations, run locally through Docker Compose and in tests through Testcontainers
- a minimal same-origin browser demo (`/demo/index.html`) for inspecting the API's HTTP traffic, JWT bearer authentication, and task ownership with the browser's own DevTools; the access token lives only in memory and is never written to a cookie or persistent storage
- 360+ tests, including dedicated security, ownership, and logging-safety suites
- a README documenting current behavior, the security filter chain, and known limitations

---

## Repository Structure

```text
software-engineering-learning-program/
│
├── README.md
│
├── month-01/
│   └── library-management-system/
│       ├── design/
│       │   ├── requirements.md
│       │   ├── design-notes.md
│       │   └── diagram.md
│       │
│       ├── database/
│       │   ├── schema.sql
│       │   ├── er-diagram.md
│       │   └── example-queries.sql
│       │
│       └── src/
│
├── month-02/
│   ├── book-store-api/
│   │   ├── README.md
│   │   ├── pom.xml
│   │   ├── docs/
│   │   │   ├── design.md
│   │   │   └── testing.md
│   │   │
│   │   └── src/
│   │       ├── main/java/com/yahia/bookstore/
│   │       │   ├── Book.java
│   │       │   ├── BookController.java
│   │       │   ├── BookRepository.java
│   │       │   ├── BookRequest.java
│   │       │   ├── BookService.java
│   │       │   └── BookStoreApplication.java
│   │       └── test/java/com/yahia/bookstore/
│   │           ├── BookCollectionTest.java
│   │           ├── BookDeletionTest.java
│   │           └── BookReplacementTest.java
│   │
│   └── movie-rental-system/
│       ├── README.md
│       ├── pom.xml
│       ├── docs/
│       │   ├── requirements.md
│       │   ├── design.md
│       │   └── testing.md
│       │
│       └── src/
│           ├── main/java/
│           │   ├── Movie.java
│           │   ├── Customer.java
│           │   ├── Rental.java
│           │   └── RentalService.java
│           └── test/java/
│               ├── MovieTest.java
│               ├── CustomerTest.java
│               ├── RentalTest.java
│               ├── RentalServiceTest.java
│               └── RentalWorkflowIntegrationTest.java
│
└── month-03/
    └── secure-tasks-api/
        ├── README.md
        ├── pom.xml
        ├── compose.yaml
        ├── .env.example
        └── src/
            ├── main/java/com/yahia/securetasks/
            │   ├── SecurityConfig.java
            │   ├── AuthController.java
            │   ├── UserController.java
            │   ├── TaskController.java
            │   ├── JwtTokenService.java
            │   ├── JwtConfig.java
            │   ├── TaskService.java
            │   ├── TaskRepository.java
            │   └── ... (registration, login, DTOs, exception handling)
            │
            ├── main/resources/
            │   ├── application.properties
            │   ├── db/migration/
            │   │   ├── V1__create_users_table.sql
            │   │   └── V2__create_tasks_table.sql
            │   └── static/demo/
            │       ├── index.html
            │       ├── app.js
            │       └── styles.css
            │
            └── test/java/com/yahia/securetasks/
                ├── SecurityFilterChainTests.java
                ├── DemoStaticResourceSecurityTests.java
                ├── TaskOwnershipTests.java
                ├── JwtAuthenticationTests.java
                └── ... (registration, login, logging-safety, and server tests)
```
