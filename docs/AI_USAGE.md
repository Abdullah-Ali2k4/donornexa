# AI usage log

AI tool used: Claude Code (Anthropic).

| Date | What was generated | Files |
|---|---|---|
| 2026-11-13 | `.gitignore`, layer package placeholders, static index page, architecture doc | `.gitignore`, `src/main/java/com/donornexa/*/package-info.java`, `src/main/resources/static/index.html`, `docs/ARCHITECTURE.md` |
| 2026-11-27 | Test isolation against in-memory H2 DB, integration test, ignore data/ | `backend/src/test/resources/application.yaml`, `backend/src/test/java/org/donornexa/backend/service/DonorServiceIntegrationTest.java`, `.gitignore`, `docs/AI_USAGE.md` |
| 2026-11-28 | Canonical CNIC, mobile, and email validation (server + JS), V6 unique CNIC migration, tests | `V6__donor_cnic_and_validation.sql`, `validation/*`, `Donor.java`, `Donor*Request/Response.java`, `DonorService.java`, `static/js/validation.js`, `DonorValidationApiTest.java`, `InputPatternsTest.java` |
| 2026-11-28 | Server-wide timezone hardening (issue #28): explicit Asia/Karachi zone in ClockConfig, JVM default, Hibernate/Jackson config, entities and docs | `ClockConfig.java`, `BackendApplication.java`, `application.yaml`, `application.yaml` (test), `Donor.java`, `User.java`, `ELIGIBILITY.md` |
| 2026-11-28 | Error log for cross-cutting hardening (#28/#38): logback-spring.xml writing WARN+ to logs/error.log; GlobalExceptionHandler logs status/path/message only, never request bodies or personal identifiers | `logback-spring.xml`, `GlobalExceptionHandler.java` |
