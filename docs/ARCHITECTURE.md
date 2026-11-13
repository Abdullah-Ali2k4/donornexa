# DonorNexa: Architecture

## Overview

DonorNexa is a single Spring Boot application that serves both the static HTML/CSS/JS pages (from `src/main/resources/static/`) and the JSON REST API (under `/api/...`). The code follows three layers: **controller → service → repository**. Controllers handle HTTP, services hold the business rules and transactions, and repositories talk to the database. All data lives in one PostgreSQL 17 database running in Docker, and Flyway creates and evolves the schema from versioned SQL files in `src/main/resources/db/migration/`.

## Diagram

![DonorNexa architecture: one Spring Boot app, three layers, one database](architecture.svg)


## Layers

| Layer | Folder | What it does | What it must never do |
|---|---|---|---|
| Config | `config/` | Security rules (login, session, CSRF, roles), scheduling setup | Contain business logic |
| Controller | `controller/` | Map URLs, validate input, call **one** service method, return a DTO and status code | Use a repository directly, contain business rules, return an entity |
| Service | `service/` | Apply business rules, own `@Transactional` boundaries, write audit rows | Know about HTTP (requests, responses, status codes) |
| Repository | `repository/` | Spring Data JPA interfaces and queries | Contain business rules or call services |
| Entity | `entity/` | One JPA class per table | Be sent to the browser as JSON |
| DTO | `dto/` | Java records for JSON in/out | Hold logic or JPA annotations |
| Exception | `exception/` | Custom exceptions + one `@RestControllerAdvice` returning `{ status, error, message, path }` | Swallow errors silently or leak stack traces |

## Folder structure

```
donornexa/
├── docker-compose.yml
├── pom.xml
├── docs/
│   ├── ARCHITECTURE.md
│   ├── architecture.svg
│   └── AI_USAGE.md
└── src/
    └── main/
        ├── java/com/donornexa/
        │   ├── config/
        │   ├── controller/
        │   ├── service/
        │   ├── repository/
        │   ├── entity/
        │   ├── dto/
        │   └── exception/
        └── resources/
            ├── application.yml
            ├── db/migration/
            └── static/
                └── index.html
```

## Key flows

### 1. Hospital creates a request
1. `POST /api/requests`: Spring Security checks the session, CSRF token and `HOSPITAL` role.
2. The controller validates the DTO and calls `RequestService.createRequest(...)`.
3. In **one transaction**, the service checks the rule "max 3 open Critical per hospital" (409 if blocked), saves the `BloodRequest`, and writes an audit row for the new status.
4. If any step fails, the whole transaction rolls back, so there's never a request without its audit row. Returns **201 Created**.

### 2. Donor accepts a request
1. `POST /api/requests/{id}/accept`: role `DONOR`.
2. In a `@Transactional` service method, the request row is loaded with **`SELECT … FOR UPDATE`**, which locks it until the transaction ends.
3. With the lock held, the service checks that units are still needed. If the request is already full, it returns **409**, so two donors accepting at the same time can never over-allocate.
4. Otherwise it records the acceptance, updates the counts/status, writes the audit row, and only now reveals contact details (also audited).

### 3. Expiry job (every 5 minutes)
1. A `@Scheduled(fixedRate = 5 min)` method (scheduling is switched on in `config/`) calls `RequestService.expireOverdueRequests()`. It never touches a repository directly.
2. In one transaction, the service finds open requests past their deadline, marks them `EXPIRED`, and writes an audit row for each status change.

## Left out on purpose

No microservices, no Nginx, no message queues: one app, one database and one team of three make these unnecessary overhead. Spring Boot already serves static files, and `@Scheduled` covers the only background work.
