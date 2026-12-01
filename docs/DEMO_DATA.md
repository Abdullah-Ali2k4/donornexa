# Demo data and SQL dump (Issue #36)

DonorNexa starts with only the three V12 accounts. A richer, repeatable demo
dataset is loaded on demand, so normal startup stays small and
`flyway_schema_history` holds only real migrations.

## Load it into your local database

```bash
cd backend
./mvnw spring-boot:run -Dspring-boot.run.profiles=dev,demo
```

`DemoDataSeeder` (`org.donornexa.backend.demo`) runs once at startup under the
`demo` profile. It works in a single transaction, and it skips itself when
`demo-donor-01@donornexa.pk` already exists, so restarting never duplicates
rows. All demo accounts use the password `DemoPass123!`.

| Data | Amount |
|---|---|
| Donors (`demo-donor-01..30@donornexa.pk`) | 30, all 8 blood groups, 10 cities |
| Hospitals (`demo-hosp-01..05@donornexa.pk`) | 5: 3 VERIFIED (with inventory, some groups at 0), 1 PENDING, 1 REJECTED (with a reason) |
| Blood requests | 23: 10 OPEN (never more than 3 CRITICAL per hospital), 4 FULFILLED, 2 CLOSED, 4 EXPIRED, 3 CANCELLED, spread over about 14 weeks |
| Matches, donations, notifications, audit rows | All six match statuses, 7 completed donations, SYSTEM audit rows with no actor or IP |

Some open requests carry a patient name and phone number in `notes`, to show that
`/api/public/emergencies` never returns free text.

### Boundary fixtures

Dates are computed from the application `Clock`, so these donors sit on the
limits whenever the seed runs.

| Donor | Case |
|---|---|
| `demo-donor-01` | Exactly 18 years old (eligible) |
| `demo-donor-02` | Exactly 60 years old (eligible) |
| `demo-donor-03` | Exactly 50.00 kg (eligible) |
| `demo-donor-04` | Active but marked unavailable (not eligible) |
| `demo-donor-05` | Blocked account (not eligible) |
| `demo-donor-06` | Last donation 89 days ago (still in cool-down) |
| `demo-donor-07` | Last donation 90 days ago (eligible again) |

Donations are inserted with plain SQL, so the real `trg_donations_after_insert`
trigger sets `donors.last_donation_date`.

## `sql/donornexa.sql`

A full H2 script (schema, Flyway history, data, view and trigger) that
reproduces the demo database without running the app.

```sql
-- in a new, empty H2 database; the compiled backend classes must be on the classpath
RUNSCRIPT FROM 'sql/donornexa.sql';
```

H2 resolves the trigger class `org.donornexa.backend.trigger.DonationCompletionTrigger`
by name, so the restoring JVM needs `backend/target/classes` (or the app jar) on
its classpath. The script ends with `ALTER VIEW ... RECOMPILE` because H2 writes
`v_request_fulfilment` before the tables it reads.

The dump is a snapshot taken on the day it was generated. Its dates do not move,
so the 89- and 90-day boundary donors age with it. Regenerate it whenever a
migration or the seed changes:

```bash
cd backend
./mvnw test -Dtest=DemoSeedAndDumpIntegrationTest -Ddonornexa.regenerateDump=true
```

## Tests

`DemoSeedAndDumpIntegrationTest` (runs in `./mvnw verify`) checks:

- volumes, blood groups, statuses and the CRITICAL cap;
- each boundary donor against `DonorEligibilityService`;
- that running the seeder twice more changes no table;
- that the public board hides patient details;
- that the committed dump restores into an empty database, the view returns one
  row per request, `Flyway.validate()` passes, and a new donation still fires
  the trigger.
