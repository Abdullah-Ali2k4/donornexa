# DonorNexa

DonorNexa is a role-based blood request portal for hospitals and donors in Pakistan. It helps verified hospitals find eligible donors, manage requests, and record completed donations.

## Project purpose

The CEP describes delays and privacy risks when hospitals use phone calls and public messages to find blood donors. DonorNexa gives hospitals a private request workflow and gives the public a limited emergency board.

The system screens donor eligibility, matches compatible blood groups, and uses past response history when it ranks donors. A hospital sees a donor's contact details after the donor accepts an offer. The system records that contact reveal in its audit log.

## How a request moves through DonorNexa

1. A verified hospital creates a blood request with its blood group, number of units, urgency, and required-by time.
2. DonorNexa checks the hospital status and request rules. The matching service checks blood compatibility and donor eligibility.
3. The service scores and ranks eligible donors. It creates offers for up to five donors for a Standard or Urgent request, and up to ten for a Critical request.
4. Donors accept or decline offers. The hospital can view contact details after a donor accepts.
5. The hospital records completed donations. The app updates inventory and donor donation dates. A scheduled job expires overdue requests and marks unanswered offers.

The public emergency board shows request details that help donors decide whether to respond. It does not show patient names, phone numbers, or free-text notes.

## Roles

| Role | Main actions |
|---|---|
| Guest | View public emergency requests, register, and sign in. |
| Donor | Manage a profile and availability, review compatible offers, respond to offers, and view donation history. |
| Verified hospital | Create and manage blood requests, review matches, reveal accepted donors' contact details, and record completed donations. |
| Admin | Verify hospitals, manage accounts and cities, set the donation cool-down period, and review reports and audit records. |

Hospitals must pass admin verification before they can create or manage requests.

## Screenshots

| Public page (light) | Public page (dark) | Emergency board |
|---|---|---|
| ![Public landing page in light mode](docs/screenshots/landing-light.png) | ![Public landing page in dark mode](docs/screenshots/landing-dark.png) | ![Emergency board in dark mode](docs/screenshots/landing-emergencies-dark.png) |

| Donor dashboard | Hospital dashboard | Admin dashboard |
|---|---|---|
| ![Donor dashboard in dark mode](docs/screenshots/donor-dark.png) | ![Hospital dashboard in dark mode](docs/screenshots/hospital-dark.png) | ![Admin dashboard in dark mode](docs/screenshots/admin-dark.png) |

## CEP requirements and evidence

This table shows where the project addresses the CEP. “In code and tests” means the repository has implementation and automated checks for that area. It does not mean every non-functional target has been measured.

| CEP area | DonorNexa implementation | Evidence and status |
|---|---|---|
| Guest, donor, hospital, and admin roles | Separate role access, hospital verification, donor profiles, and role dashboards. | [Security verification](docs/VERIFICATION.md#security-validation-and-hardening) and screenshots. In code and tests. |
| Blood compatibility and eligibility | ABO/Rh compatibility data; donor age 18–60, weight of at least 50 kg, active account, availability, and a 90-day donation cool-down. | [Eligibility guide](docs/ELIGIBILITY.md) and [verification matrix](docs/VERIFICATION.md#cep-section-5-rules-to-tests). In code and tests. |
| Donor ranking and outreach | The service ranks eligible donors by blood group, city, donation recency, and response history. It offers to five donors for Standard/Urgent requests and ten for Critical requests. | [Matching implementation](backend/src/main/java/org/donornexa/backend/service/MatchingService.java), [matching properties](backend/src/main/java/org/donornexa/backend/config/MatchingProperties.java), and [matching tests](backend/src/test/java/org/donornexa/backend/service/MatchingServiceIntegrationTest.java). In code and tests. |
| Capacity, misuse, and expiry | Transactions protect unit allocation. A hospital can have at most three open Critical requests. Repeated cancellations reduce its trust score. A scheduled job expires overdue requests and marks unanswered offers. | [Request expiry guide](docs/REQUEST_EXPIRY.md) and [verification matrix](docs/VERIFICATION.md#cep-section-5-rules-to-tests). In code and tests. |
| Privacy, sessions, and audit | Public requests omit patient contact information. Sessions, CSRF protection, role checks, and audited contact reveals protect account and donor data. | [Security verification](docs/VERIFICATION.md#security-validation-and-hardening). In code and tests. |
| Database and reports | Flyway migrations build the H2 schema. The project includes an ERD, the <code>v_request_fulfilment</code> view, the donation trigger, five documented queries, and a restorable H2 SQL dump. | [Schema](docs/SCHEMA.md), [queries](docs/QUERIES.md), and [demo data and dump](docs/DEMO_DATA.md). The demo data has 30 donors, 5 hospitals, and 23 requests. The report still needs to explain 3NF and justify database design choices. |
| Responsive use and accessibility | The app has public and role dashboard pages with light and dark views, and it uses hand-written CSS. | [Design notes](docs/DESIGN.md) and screenshots show the interface. The repository does not record the required CSS percentage or keyboard-accessibility checks. |
| Performance | The CEP target is under two seconds per page on localhost. | The repository does not record measurements for this target. Concurrency tests do not measure page load time. |
| Required programming stack | The CEP names PHP with PDO, MySQL/MariaDB, and XAMPP/Apache. DonorNexa uses Java 21, Spring Boot, H2, and Flyway. | The course instructor approved this stack change. It is an approved deviation from the CEP's listed stack. |

## Quick start

Install JDK 21. You do not need a separate Maven install; the repository includes the Maven wrapper.

From the repository root, run the command for your shell.

PowerShell:

<pre><code>cd backend
.\mvnw.cmd spring-boot:run</code></pre>

macOS or Linux:

<pre><code>cd backend
./mvnw spring-boot:run</code></pre>

Open <http://localhost:9000>. The app stores its local H2 database under <code>backend/data/</code>.

### Run the verification suite

The suite uses disposable in-memory H2 databases. It does not use the local database file.

PowerShell:

<pre><code>cd backend
.\mvnw.cmd verify</code></pre>

macOS or Linux:

<pre><code>cd backend
./mvnw verify</code></pre>

## Demo accounts and data

The V12 migration creates one Admin, one Donor, and one Verified Hospital account. All three accounts use the password <code>DemoPass123!</code>.

| Role | Email |
|---|---|
| Admin | <code>admin@donornexa.pk</code> |
| Donor | <code>donor@donornexa.pk</code> |
| Verified hospital | <code>hospital@donornexa.pk</code> |

To load the larger demo dataset, start the app with the <code>dev</code> and <code>demo</code> profiles:

PowerShell:

<pre><code>cd backend
.\mvnw.cmd spring-boot:run "-Dspring-boot.run.profiles=dev,demo"</code></pre>

macOS or Linux:

<pre><code>cd backend
./mvnw spring-boot:run -Dspring-boot.run.profiles=dev,demo</code></pre>

The demo profile adds 30 donors, 5 hospitals, and 23 blood requests. It also creates matches, donations, notifications, and audit rows. The seeder skips the data if it finds its marker donor, so a restart does not add the same demo rows again.

**All seeded accounts, people, requests, and activity are synthetic demo data.**

### Reset the local database

Stop the app before you reset the local database. Run one command from <code>backend/</code>. This removes local accounts and demo records. The next app run creates the database and reapplies its migrations.

PowerShell:

<pre><code>Remove-Item data/donornexa.mv.db, data/donornexa.trace.db -ErrorAction SilentlyContinue</code></pre>

macOS or Linux:

<pre><code>rm -f data/donornexa.mv.db data/donornexa.trace.db</code></pre>

These commands remove only the local H2 files. They do not remove test databases or test results.

## CEP submission checklist

The CEP asks for one ZIP file with the complete source code, SQL dump, README, a 10–15 page project report, and a 3–5 minute demo video. The video is optional but recommended.

| Deliverable | Current repository status |
|---|---|
| Source code | Present in this repository. |
| SQL dump | Present at [sql/donornexa.sql](sql/donornexa.sql). The H2 trigger needs compiled backend classes or the app JAR on the restore classpath. |
| README | This file. |
| Project report | The CEP asks for problem analysis, use cases, ERD, schema, algorithm explanation, screenshots, test cases, security measures, and limitations. The report must also map each required concept to its file or class. The report is not in this repository yet. |
| Individual contributions | The CEP assesses each student separately. Edit [docs/CONTRIBUTIONS.md](docs/CONTRIBUTIONS.md) to record the team's agreed contribution summary. |
| AI-use declaration | [AI usage log](docs/AI_USAGE.md). The CEP says authors must declare generated code and understand it for the viva. |
| Demo video | Placeholder below. Record a 3–5 minute walkthrough if the team chooses to include this recommended item. |
| Final ZIP | Package the source, dump, README, report, and any included demo video for submission. |

## Demo video

> **Video placeholder:** Add the team's 3–5 minute DonorNexa walkthrough here. The CEP marks the video optional but recommends it.

## Documentation

- [Architecture](docs/ARCHITECTURE.md)
- [Eligibility](docs/ELIGIBILITY.md)
- [Request expiry](docs/REQUEST_EXPIRY.md)
- [Demo data and SQL dump](docs/DEMO_DATA.md)
- [Backend verification](docs/VERIFICATION.md)
- [Database schema and ERD](docs/SCHEMA.md)
- [SQL queries](docs/QUERIES.md)
- [Audit log design](docs/AUDITING.md)
- [Security verification](docs/VERIFICATION.md#security-validation-and-hardening)
- [Frontend design](docs/DESIGN.md)
- [AI usage log](docs/AI_USAGE.md)
- [Team contributions](docs/CONTRIBUTIONS.md), an editable draft.
