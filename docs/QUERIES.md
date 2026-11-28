# DonorNexa SQL View & Five Documented Queries (CEP Sections 7d & 7g)

This document catalogs the database `VIEW` and the five meaningful `JOIN` / aggregate queries implemented in the codebase for CEP sections 7(d) and 7(g).

---

## 1. Database VIEW: `v_request_fulfilment` (`V9__request_fulfilment_view.sql`)

Why `v_request_fulfilment` instead of duplicating eligibility in SQL:
- `DonorEligibilityService` already owns donor eligibility rules (age, weight, availability, account status, and admin-configurable cool-down days) using an injected `Clock`.
- Putting eligibility in a separate SQL view would create two competing sources of truth.
- `v_request_fulfilment` has a single owner in SQL and summarizes per-request match and donation fulfilment cleanly without exposing hospital contact numbers or free-text request notes.

```sql
CREATE VIEW v_request_fulfilment AS
SELECT
    r.id AS request_id,
    r.hospital_id,
    h.name AS hospital_name,
    c.name AS city_name,
    r.blood_group,
    r.urgency,
    r.status,
    r.units_needed,
    r.units_fulfilled,
    COALESCE(SUM(d.units), 0) AS donated_units,
    CASE
        WHEN r.units_needed > COALESCE(SUM(d.units), 0)
        THEN r.units_needed - COALESCE(SUM(d.units), 0)
        ELSE 0
    END AS remaining_units,
    CAST(
        ROUND(
            CASE
                WHEN r.units_needed > 0
                THEN (COALESCE(SUM(d.units), 0) * 100.0) / r.units_needed
                ELSE 0.0
            END,
            2
        ) AS DECIMAL(5, 2)
    ) AS fulfilment_pct,
    COUNT(DISTINCT m.id) AS total_matches,
    COUNT(DISTINCT CASE WHEN m.status = 'ACCEPTED' THEN m.id END) AS accepted_matches,
    COUNT(DISTINCT CASE WHEN m.status = 'COMPLETED' THEN m.id END) AS completed_matches,
    COUNT(d.id) AS donation_count,
    MAX(d.donated_on) AS last_donated_on,
    r.created_at,
    r.expires_at
FROM blood_requests r
JOIN hospitals h ON h.id = r.hospital_id
JOIN cities c ON c.id = h.city_id
LEFT JOIN request_matches m ON m.request_id = r.id
LEFT JOIN donations d ON d.match_id = m.id
GROUP BY
    r.id, r.hospital_id, h.name, c.name, r.blood_group, r.urgency,
    r.status, r.units_needed, r.units_fulfilled, r.created_at, r.expires_at;
```

---

## 2. Five Documented JOIN & Aggregate Queries

### Query 1 — Requests per Week (`AdminStatsRepository` / `AdminStatsService`, Issue #15)
Fetches requests created within `[from, to)` (`Asia/Karachi` day boundaries) and groups them into Monday-start ISO weeks, zero-filling empty weeks:

```sql
SELECT created_at
FROM blood_requests
WHERE created_at >= ?
  AND created_at < ?
ORDER BY created_at ASC;
```

### Query 2 — Demand vs. Supply per Blood Group (`AdminStatsRepository`, Issue #15)
Aggregates completed donations per request in a CTE **before** joining `blood_requests` and `blood_inventory`, ensuring neither row multiplication nor compatibility-pair expansion inflates totals:

```sql
WITH completed AS (
    SELECT m.request_id, COALESCE(SUM(d.units), 0) AS units
    FROM donations d
    JOIN request_matches m ON m.id = d.match_id
    GROUP BY m.request_id
), demand AS (
    SELECT r.blood_group,
           SUM(CASE
               WHEN r.units_needed - COALESCE(c.units, 0) > 0
               THEN r.units_needed - COALESCE(c.units, 0)
               ELSE 0
           END) AS units
    FROM blood_requests r
    LEFT JOIN completed c ON c.request_id = r.id
    WHERE r.status = 'OPEN'
      AND r.expires_at > ?
    GROUP BY r.blood_group
), supply AS (
    SELECT blood_group, SUM(units_available) AS units
    FROM blood_inventory
    GROUP BY blood_group
)
SELECT g.donor_group AS blood_group,
       COALESCE(d.units, 0) AS demand_units,
       COALESCE(s.units, 0) AS supply_units
FROM (SELECT DISTINCT donor_group FROM blood_compatibility) g
LEFT JOIN demand d ON d.blood_group = g.donor_group
LEFT JOIN supply s ON s.blood_group = g.donor_group;
```

### Query 3 — Cohort Fulfilment Rate (`AdminStatsRepository`, Issue #15)
Computes unit-weighted fulfilment across `FULFILLED`, `EXPIRED`, and `CLOSED` cohorts (`NULLIF`/service guard prevents divide-by-zero when empty):

```sql
WITH completed AS (
    SELECT m.request_id, COALESCE(SUM(d.units), 0) AS units
    FROM donations d
    JOIN request_matches m ON m.id = d.match_id
    GROUP BY m.request_id
)
SELECT COUNT(*) AS cohort_requests,
       COALESCE(SUM(r.units_needed), 0) AS total_requested_units,
       COALESCE(SUM(COALESCE(c.units, 0)), 0) AS total_completed_units
FROM blood_requests r
LEFT JOIN completed c ON c.request_id = r.id
WHERE r.created_at >= ?
  AND r.created_at < ?
  AND r.status IN ('FULFILLED', 'EXPIRED', 'CLOSED');
```

### Query 4 — Donor Donation History (`ReportQueryRepository.findDonorDonationHistory`, Issue #37 / #31)
Multi-table `JOIN` spanning `donations → request_matches → blood_requests → hospitals → cities` plus `LEFT JOIN users` for the verifying staff account, ordered newest first:

```sql
SELECT d.id AS donation_id,
       d.match_id,
       r.id AS request_id,
       r.blood_group,
       d.units,
       d.donated_on,
       h.name AS hospital_name,
       c.name AS city_name,
       COALESCE(v.name, v.email, 'Verified Staff') AS verified_by_display
FROM donations d
JOIN request_matches m ON m.id = d.match_id
JOIN blood_requests r ON r.id = m.request_id
JOIN hospitals h ON h.id = r.hospital_id
JOIN cities c ON c.id = h.city_id
LEFT JOIN users v ON v.id = d.verified_by
WHERE m.donor_id = ?
ORDER BY d.donated_on DESC, d.id DESC;
```

### Query 5 — Audit Trail with Actor Resolution (`ReportQueryRepository.findAuditTrailWithActors`, Issue #37 / #35)
Uses **`LEFT JOIN users`** rather than `INNER JOIN` because background jobs (e.g., expiry sweep) write rows with `actor_user_id IS NULL` (`SYSTEM`), and deleted accounts set `actor_user_id` to `NULL` via `ON DELETE SET NULL`. An inner join would silently drop those audit entries:

```sql
SELECT a.id,
       a.entity,
       a.entity_id,
       a.action,
       a.old_value,
       a.new_value,
       a.actor_user_id,
       COALESCE(u.name, u.email, 'SYSTEM') AS actor_display,
       u.user_role AS actor_role,
       a.ip_address,
       a.occurred_at
FROM audit_logs a
LEFT JOIN users u ON u.id = a.actor_user_id
ORDER BY a.occurred_at DESC, a.id DESC
FETCH FIRST ? ROWS ONLY;
```

---

## 3. Supporting Indexes
- `idx_blood_requests_status_expiry` on `blood_requests(status, expires_at)`
- `idx_matches_donor_status` on `request_matches(donor_id, status)`
- `idx_donations_match_date` on `donations(match_id, donated_on)`
- `idx_audit_logs_entity_time` on `audit_logs(entity, entity_id, occurred_at)`
