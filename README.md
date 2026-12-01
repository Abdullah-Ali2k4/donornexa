# DonorNexa

DonorNexa connects verified hospitals with eligible blood donors in Pakistan. Hospitals can publish blood requests, the system finds eligible donors, and donors can respond without exposing their contact details to the public.

## Screenshots

| Public page | Donor dashboard | Hospital dashboard | Admin dashboard |
|---|---|---|---|
| [Light](docs/screenshots/landing-light.png) · [Dark](docs/screenshots/landing-dark.png) | [View](docs/screenshots/donor-dark.png) | [View](docs/screenshots/hospital-dark.png) | [View](docs/screenshots/admin-dark.png) |

[Emergency board in dark mode](docs/screenshots/landing-emergencies-dark.png)

## Roles

- **Guest:** View public emergency requests and register or sign in.
- **Donor:** Manage a donor profile, set availability, review compatible offers, respond to offers, and view donation history.
- **Verified hospital:** Create and manage blood requests, review matches, and record completed donations. An administrator must verify a hospital before it can use these features.
- **Admin:** Verify hospitals, manage accounts and cities, set the donation cool-down period, and review reports and audit records.

## Quick start

You need JDK 21. Maven comes from the project wrapper.

<pre><code>cd backend
./mvnw spring-boot:run</code></pre>

Open <http://localhost:9000>. The app creates a local H2 database at <code>backend/data/donornexa</code>.

Run the full backend verification suite with disposable in-memory H2 databases:

<pre><code>cd backend
./mvnw verify</code></pre>

## Demo accounts and data

The V12 migration creates three synthetic accounts for local review. They all use <code>DemoPass123!</code>.

| Role | Email |
|---|---|
| Admin | <code>admin@donornexa.pk</code> |
| Donor | <code>donor@donornexa.pk</code> |
| Verified hospital | <code>hospital@donornexa.pk</code> |

To load the larger synthetic dataset, start the app with the <code>dev</code> and <code>demo</code> profiles:

<pre><code>cd backend
./mvnw spring-boot:run -Dspring-boot.run.profiles=dev,demo</code></pre>

This adds 30 donors, 5 hospitals, and 23 blood requests, plus related matches, donations, notifications, and audit rows. The seeder runs once and skips the data when it finds its marker donor. All seeded accounts use <code>DemoPass123!</code>. **All seeded people, accounts, requests, and activity are synthetic demo data.**

To reset the local database, stop the app. Run one command from <code>backend/</code>. This removes local account and demo data. The next app run creates a new database and reapplies the migrations.

PowerShell:

<pre><code>Remove-Item data/donornexa.mv.db, data/donornexa.trace.db -ErrorAction SilentlyContinue</code></pre>

macOS or Linux:

<pre><code>rm -f data/donornexa.mv.db data/donornexa.trace.db</code></pre>

These commands remove only the local H2 database files. The test suite uses in-memory databases, so this reset does not remove test data or results.

## Demo video

> **Demo video coming soon.** The team will add a video walkthrough here.

## Documentation

- [Architecture](docs/ARCHITECTURE.md)
- [Demo data and SQL dump](docs/DEMO_DATA.md)
- [Backend verification](docs/VERIFICATION.md)
- [Database schema](docs/SCHEMA.md)
- [Security](docs/SECURITY.md)
- [Query reference](docs/QUERIES.md)
- [Frontend design](docs/DESIGN.md)

## Team and contributions

This summary follows the project Git history.

| Team member | Contributions |
|---|---|
| Syed Abdullah Ali | Application foundation, core donor registration and profile work, eligibility rules, and error handling. |
| Hamza Ali | Backend request, matching, hospital and admin workflows; frontend pages and dashboards; demo data, verification, and project documentation. |
| Abdul Wali Dal | Donor self-service features and scheduled expiry of overdue requests. |

## Stack and project limits

The CEP brief specified PHP and MySQL. The course instructor approved this project’s use of Java 21, Spring Boot, and H2 instead. The backend uses Flyway migrations to manage the database schema.

The SQL dump at <code>sql/donornexa.sql</code> restores an H2 database. The H2 trigger <code>trg_donations_after_insert</code> loads <code>org.donornexa.backend.trigger.DonationCompletionTrigger</code>, so the restoring Java process needs the compiled backend classes or application JAR on its classpath.

Concurrency safety is covered by automated latch-based tests. The project has not been verified by production load testing.
