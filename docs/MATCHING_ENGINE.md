# How donor matching works (Issue #10)

This guide explains how DonorNexa chooses donors for a blood request. It is
written for someone who is learning the project. The matching code is in the
backend and works with the database tables that already exist.

## Where matching fits in DonorNexa

A hospital makes a request because it needs blood. The matching service uses
that saved request to build a fair shortlist of donors. The donors still need
to accept an offer before a donation happens.

```mermaid
flowchart LR
    Hospital[Hospital user] --> RequestFlow[Request workflow and API]
    RequestFlow -. "will call after issue 7" .-> Matcher[MatchingService]
    Matcher --> MatchRepo[MatchingRepository]
    Matcher --> Donors[DonorRepository]
    Matcher --> Eligibility[DonorEligibilityService]
    Matcher --> Audit[AuditService]
    MatchRepo --> Database[(DonorNexa database)]
    Donors --> Database
    MatchRepo -->|saves offer and notification| Database
    Audit -->|saves audit event| Database
```

**Current boundary:** `MatchingService` is implemented as a backend service,
but no HTTP endpoint calls it yet. The hospital request workflow in issue #7
will connect a newly saved request to this service. The browser pages are a
separate part of the project.

## Matching steps

```mermaid
sequenceDiagram
    participant Caller as Request workflow (issue 7, future)
    participant Service as MatchingService
    participant MatchRepo as MatchingRepository
    participant DonorRepo as DonorRepository
    participant Rules as DonorEligibilityService
    participant Audit as AuditService
    participant DB as Database

    Caller->>Service: Match this saved request
    Service->>MatchRepo: Lock request and load its details
    MatchRepo->>DB: Read request row with FOR UPDATE
    DB-->>Service: Group, urgency, status, deadline and hospital city
    Service->>MatchRepo: Check for offers already created
    MatchRepo->>DB: Read saved request_matches
    alt Offers already exist
        MatchRepo-->>Service: Return saved donor IDs and scores
    else No offers exist yet
        Service->>MatchRepo: Find compatible donor IDs
        MatchRepo->>DB: Join donors to blood_compatibility
        DB-->>Service: Compatible donor IDs
        Service->>DonorRepo: Load donor, account and city details
        DonorRepo->>DB: Fetch those donor profiles
        Service->>MatchRepo: Load past response counts
        MatchRepo->>DB: Count answered and unanswered offers
        Service->>Rules: Check each donor's eligibility
        Rules-->>Service: Eligible donors only
        Service->>Service: Score, sort and choose outreach limit
        loop Each selected donor
            Service->>MatchRepo: Save PENDING match
            MatchRepo->>DB: Insert request_matches row
            Service->>MatchRepo: Save notification
            MatchRepo->>DB: Insert notifications row
            Service->>Audit: Record match creation
            Audit->>DB: Insert audit_logs row
        end
        Service-->>Caller: Return selected donor IDs and scores
    end
```

The diagram shows the whole batch inside one database transaction. If saving a
match, its notification, or its audit event fails, all writes from that batch
are rolled back together.

## How a donor gets onto the shortlist

### 1. The request must still be active

The service reads the request from the database. It only matches a request with
status `OPEN` whose deadline is still in the future. The hospital city is used
to give a small ranking bonus when a donor has the same city ID. The service
does not calculate distance.

### 2. Blood groups must be compatible

The service looks up the `blood_compatibility` table. It treats the donor's
blood group as the group being given and the request's blood group as the group
needed. This is a filter: a donor whose blood is incompatible is never scored
or notified, even for a Critical request.

### 3. The donor must be eligible

The service reuses `DonorEligibilityService`. A donor must meet the project's
age and weight rules, have an active account, be available, and have passed
the configured donation cooldown. A donor with no recorded last donation date
passes the cooldown interval check; the other eligibility rules still apply.
Matching does not copy those rules into a second place.

### 4. Eligible donors receive a score

Each score is out of 100 points:

| What is checked | Points |
| --- | ---: |
| Donor has the exact requested blood group | 40 |
| Donor lives in the hospital's city | 25 |
| Time since last donation, up to 180 days | Up to 20 |
| Donor's past response rate | Up to 15 |

For recency, each day after the last donation adds part of the 20 points, up
to the 180-day cap. A donor with no recorded donation date receives the full
20 recency points; the eligibility service still checks that the donor meets
the cooldown rule.

For response rate, `ACCEPTED`, `DECLINED`, and `COMPLETED` offers count as
responses. `NO_RESPONSE` counts as no response. `PENDING` and `WITHDRAWN`
offers are left out. A donor with no resolved offers starts with a neutral
response rate of 0.5, worth 7.5 points.

The service sorts highest score first. If two donors have the same score, the
lower donor ID comes first so the result stays predictable.

### 5. The request urgency sets the shortlist size

Normal and Urgent requests use the standard limit. Critical requests use the
larger Critical limit. Both limits can be changed before the app starts:

| Environment variable | Default | Meaning |
| --- | ---: | --- |
| `DONORNEXA_MATCHING_STANDARD_LIMIT` | 5 | Maximum donors for Normal or Urgent |
| `DONORNEXA_MATCHING_CRITICAL_LIMIT` | 10 | Maximum donors for Critical |

The Critical limit must be greater than the standard limit. If fewer eligible
compatible donors exist, the service returns the smaller number available.
Restart the app after changing these environment variables.

### 6. The service creates offers, not donations

For each selected donor, the service writes:

1. A `request_matches` row with status `PENDING`. It links the request to the
   donor profile and stores the score.
2. A `notifications` row for the donor's user account. The message says a
   compatible request is available; it does not include patient notes or
   contact details. It is an unread inbox row in the database; this service
   does not send email or SMS.
3. An `audit_logs` row recording the new match status, `null → PENDING`.

These rows are saved in one transaction. The matching service does not accept
the offer, reserve blood units, or record a completed donation. Donor acceptance
and reservation belong to issue #11; donation completion belongs to issue #29.

## Why the request row is locked

The database query uses `SELECT ... FOR UPDATE` on the request row. This is a
row-level write lock. It means two matching calls for the same request cannot
both decide that no offers exist and send duplicate batches. The second call
waits for the first transaction to finish. If the first transaction commits,
the waiting call sees its offers; if it rolls back, the waiting call can
continue and build its own batch. Other requests use different rows and can
proceed at the same time.

The service also handles a repeated call while a request is still open and
unexpired: if offers already exist, it returns the saved donor IDs and scores
without creating more matches or notifications. If no eligible donors are
found, it saves nothing, so a later call can check again.

## Why the code uses `Clock` and `Instant`

`Instant` is one exact moment in time. `Clock` is the time source that provides
that moment. The service gets one `Instant` after locking the request. It uses
that same moment to check the deadline and to get the date for eligibility and
scoring. Tests can provide a fixed `Clock`, so time-based rules can be checked
without waiting for the real clock to reach a particular date.

## Can I use `curl` to run matching now?

Not yet. There is no matching HTTP endpoint in issue #10, so `curl` has no URL
that calls this service. Today the matching service can be exercised through
its backend integration tests. Once the request endpoint in issue #7 is wired
to matching, that endpoint can be tested with `curl` (and will also require
the project's authentication and CSRF rules from issue #4).
