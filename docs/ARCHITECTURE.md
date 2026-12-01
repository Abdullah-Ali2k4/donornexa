# DonorNexa architecture

## Overview

DonorNexa runs as one Spring Boot application. It serves the web pages from the backend and handles the JSON API. Controllers handle HTTP. Services apply rules and transactions. Repositories read and write data through Spring Data JPA.

The backend uses Java 21, Spring Boot 4.1.2, and an H2 file database. Flyway applies the SQL migrations in order. The normal server port is <code>9000</code>.

## Diagram

![DonorNexa architecture diagram](architecture.svg)

Editable Mermaid source: [architecture.mmd](architecture.mmd).

## Repository layout

<pre><code>donornexa/
├── backend/
│   ├── mvnw
│   ├── pom.xml
│   └── src/main/
│       ├── java/org/donornexa/backend/
│       │   ├── config/
│       │   ├── controller/
│       │   ├── demo/
│       │   ├── dto/
│       │   ├── entity/
│       │   ├── exception/
│       │   ├── repository/
│       │   ├── scheduling/
│       │   ├── security/
│       │   ├── service/
│       │   ├── trigger/
│       │   └── validation/
│       └── resources/
│           ├── application.yaml
│           ├── db/migration/
│           └── static/
├── docs/
└── sql/donornexa.sql</code></pre>

## Request path

A browser loads HTML, CSS, and JavaScript from <code>backend/src/main/resources/static/</code>. The JavaScript calls controllers under <code>/api/</code>. Controllers validate request DTOs and pass work to services. Services enforce eligibility, role, hospital verification, workflow, and transaction rules. Repositories access the database.

A verified hospital creates requests through <code>BloodRequestService</code>. <code>MatchingService</code> finds eligible donors and creates offers. <code>MatchResponseService</code> handles donor replies and protects request capacity. <code>ContactRevealService</code> records authorized contact access. <code>DonationCompletionService</code> records donations and updates hospital inventory. The H2 trigger <code>trg_donations_after_insert</code> advances the donor's last donation date in the same transaction.

<code>RequestExpiryScheduler</code> starts the scheduled expiry sweep. It calls <code>RequestExpiryService</code>, which expires overdue requests and resolves pending offers. Both the schedule and service use the configured application clock.

## Main packages

| Package | Responsibility |
|---|---|
| <code>config/</code> | Spring configuration, security, scheduling, clock, and logging setup. |
| <code>controller/</code> | Web page routes and JSON API endpoints. |
| <code>demo/</code> | Optional synthetic data seeder, active only with the <code>demo</code> profile. |
| <code>dto/</code> | Request and response objects for API data. |
| <code>entity/</code> | JPA objects that map to database tables. |
| <code>exception/</code> | Application exceptions and HTTP error handling. |
| <code>repository/</code> | Data access interfaces and focused SQL queries. |
| <code>scheduling/</code> | Scheduled request expiry entry point. |
| <code>security/</code> | User loading, session identity, account state, and access checks. |
| <code>service/</code> | Business rules and transaction boundaries. |
| <code>trigger/</code> | H2 Java trigger used after donation inserts. |
| <code>validation/</code> | Input annotations and validators. |

## Database and runtime configuration

<code>backend/src/main/resources/application.yaml</code> sets the datasource to <code>jdbc:h2:file:./data/donornexa</code> and the server port to <code>9000</code>. The path is relative to the backend process working directory. Hibernate validates the schema. Flyway migrations <code>V1</code> through <code>V12</code> create and update it.

Migration <code>V9</code> creates the <code>v_request_fulfilment</code> view. Migration <code>V8</code> creates the donation trigger <code>trg_donations_after_insert</code>, which calls <code>org.donornexa.backend.trigger.DonationCompletionTrigger</code>. The Java trigger class must be available when H2 runs the trigger, including when restoring <code>sql/donornexa.sql</code>.

Hibernate, Jackson, and the application clock use <code>Asia/Karachi</code>. The app writes errors to <code>logs/error.log</code>. The app disables the local H2 console by default. The loopback-only <code>dev</code> profile enables the console for local development.

## Build and run

Run commands from <code>backend/</code>:

<pre><code>./mvnw spring-boot:run
./mvnw verify</code></pre>

The test suite uses disposable in-memory H2 databases. It does not use the local database file.

## Scope

The project uses one backend application and one H2 database.
