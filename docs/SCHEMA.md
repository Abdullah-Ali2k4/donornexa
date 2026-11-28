# Schema completion (Issue #26)

Flyway V3–V5 extend the permanent V1/V2 schema. The database has ten CEP
tables plus `blood_compatibility` and Flyway's history table. Hibernate remains
in `validate` mode. Workflow tables are verified by JDBC tests; they do not
have unused JPA entities or feature APIs yet.

## Compatibility and data migration

- `users.active` represents account status: true is active, false is blocked.
  `user_role` remains the role column. Eligibility/security consumers retain
  their existing contracts; no duplicate status column is introduced.
- Existing names/phone/photo references remain nullable; legacy people are
  not assigned invented personal information.
- Cities are trimmed and compared case-insensitively during migration. Seeded
  names become canonical. Unseeded names are retained as reference rows with
  unknown province. Case/whitespace variants share one ID; for unseeded variants,
  the lexicographically smallest trimmed spelling is retained. Even a legacy blank
  city is retained rather than assigned an unrelated city. Future admin cleanup
  can address that explicitly.
- Request deadline remains `expires_at`; later APIs may call it `requiredBy`.
- Existing hospitals become `PENDING`, with neutral trust score 100 (0–100).
  Future onboarding supplies licence details and admin workflows verify them.
- Audit rows retain their IDs, timestamps and values. Request-linked events
  gain entity `BLOOD_REQUEST` and the same generic `entity_id`. Nullable generic
  entity fields accommodate legacy records without an identifiable entity.
- Match states: PENDING, ACCEPTED, DECLINED, NO_RESPONSE, WITHDRAWN, COMPLETED.
  A match is an offer/reservation, whereas a donation records completed units.
- Photos store paths only. No upload endpoint is introduced here.

## Deletion rules

| Parent → child | Rule | Reason |
|---|---|---|
| users → donors/hospitals | CASCADE | Profiles require accounts |
| cities → donors/hospitals | RESTRICT | A city in use cannot disappear |
| hospitals → blood_requests | RESTRICT | Preserve requests |
| blood_requests → request_matches | CASCADE | Offers belong to requests |
| donors → request_matches | RESTRICT | Preserve donor workflow history |
| request_matches → donations | RESTRICT | Preserve completed donations |
| users → donations.verified_by | RESTRICT | Preserve verifier identity |
| hospitals → blood_inventory | CASCADE | Stock belongs to hospital |
| users → notifications | CASCADE | Inbox belongs to account |
| users/requests → audit_logs | SET NULL | Audit rows outlive referenced records |

The donation FK blocks deletion of a request whose cascading match deletion
would erase completed history. Delete rules are not a replacement for the
later status-transition services. Audit `entity_id` is intentionally not an FK:
it refers to several entity types and retains historical identifiers.

## Postman walkthrough

Issue #4 now requires CSRF for registration and login before profile GET/PUT.
Follow [SECURITY.md](SECURITY.md#postman-walkthrough) alongside the payloads below.

Run the app from `backend` with `bash mvnw spring-boot:run` only when ready to
upgrade that development database. Flyway automatically migrates the configured
database at startup. Stop the app and make a separate backup of the development
H2 file before deliberately upgrading valuable local data. Verification uses
disposable databases and does not start against that file.

1. GET `http://localhost:9000/api/cities`. Select an actual returned `id`.
2. POST `/api/donors`, raw JSON (replace cityId below):

```json
{
  "email": "schema.donor@example.test",
  "password": "StrongPass123",
  "name": "Test Donor",
  "phone": "03001234567",
  "bloodGroup": "A+",
  "cityId": 1,
  "weightKg": 70,
  "dateOfBirth": "2000-01-01",
  "available": true
}
```

3. Expect 201, a Location header, cityId and city name. GET that Location.
4. PUT the same donor URL with bloodGroup, another cityId, weightKg,
   dateOfBirth and available. Name/phone are optional; omitting them preserves
   their saved values. Email/password are not changed by profile updates.
5. Unknown positive cityId returns structured 404 without partial writes;
   zero/missing cityId returns 400. The former city-text input is no longer valid.
6. Duplicate email still returns 409. Password/hash never appears in a response.

Name and phone are returned only by the existing profile DTO. Future matching
and guest endpoints must use contact-free DTOs, per Issue #12. This issue does
originally added no authentication; ownership protection is now supplied by Issue #4. Full phone/CNIC
format normalization remains Issue #38; this change enforces length only.

## Verification and ERD

`cd backend && bash mvnw test` uses #25's in-memory H2 configuration.
`SchemaMigrationTest` covers fresh installs, populated V2 upgrades, re-runs,
unique/FK/check constraints and deletion policies. `DonorCityApiTest` exercises
the real HTTP city/profile contract and unknown-city rollback. The existing
donor integration and eligibility tests remain part of the suite.

The ERD is `erd.svg`; editable Graphviz source is `erd.dot`. Re-export with
`dot -Tsvg docs/erd.dot -o docs/erd.svg` from the repository root. Edge labels
show foreign-key fields and ON DELETE behavior; use the table definitions in
the migrations as the authoritative types and constraints.
