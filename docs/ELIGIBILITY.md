# Donor eligibility (Issue #27)

## Profile rules and matching rules

Registration and profile updates require age 18–60 inclusive, weight at least
50 kg and an active account. `DonorEligibilityService.validateProfile` owns
these checks. Failures throw `BusinessRuleException` and return structured 409
responses naming the failed rule. The order is age, weight, account active.
Registration validates before saving either row. Updates are transactional:
failure rolls back all changes, including timestamps, name and phone.

Availability and donation cool-down are temporary restrictions on matching,
not on profile maintenance. A valid donor can register with `available: false`
or update their profile while waiting after a donation. `isEligible` combines
the profile rules with availability and the configured donation interval.
Exactly day 90 passes with the default; day 89 does not. A missing last donation
means no waiting period; future donation dates fail the interval check.

## Configuration

```yaml
donornexa:
  eligibility:
    cooldown-days: 90
```

`EligibilityProperties` binds and validates a positive integer, defaulting to
90 even when the property is absent. Zero/negative values prevent startup.
Override with `DONORNEXA_ELIGIBILITY_COOLDOWN_DAYS` or the Spring command-line
property. Restart the application after changing startup configuration.
Administrator screens and persisted runtime settings are delivered by #34;
this issue does not provide a settings endpoint or claim live refresh.

The existing injected `Clock` drives age and interval calculations. Tests use
a fixed clock. The application runs on a single explicit timezone
(`Asia/Karachi`): `ClockConfig` provides a `Clock` in that zone, the JVM
default timezone is set to it, and Hibernate/Jackson are configured with the
same zone (issue #28). Do not rely on the host system timezone.

## Postman

Follow [the security walkthrough](SECURITY.md#postman-walkthrough): registration
requires CSRF, and profile GET/PUT requires the donor's own login session. Updates
also require a fresh CSRF token after login. An inactive signed-in account now
receives `401` from security before profile eligibility validation.

First GET `/api/cities` and use a returned cityId in the existing registration
body documented in SCHEMA.md. Use a unique email for each new attempt.

- POST `/api/donors` with a past date of birth making the donor 17: 409,
  `Donor age must be between 18 and 60 years`; no rows saved.
- A valid date of birth and `weightKg: 49.99`: 409,
  `Donor weight must be at least 50 kg`; no rows saved.
- A valid date of birth, `weightKg: 50`, `available: false`: 201.
- PUT `/api/donors/{id}` with age/weight below the limits: 409; GET afterward
  must return the original saved profile.
- Zero/negative weight, missing required fields and future birth dates still
  return 400 through request validation.

No API currently exposes eligibility or accepts a last-donation date. The
89/90-day matching checks use persisted test fixtures rather than a new endpoint.
Do not add client-controlled active status or donation-history fields for testing.

## Verification

`cd backend && bash mvnw test` uses disposable H2 databases. Tests cover
individual rule boundaries, configuration binding/validation and overrides,
service/HTTP enforcement, committed-state rollback checks, unavailable
registration, inactive updates and profile maintenance during cool-down.
The existing city, migration, error-handling and context tests remain included.
