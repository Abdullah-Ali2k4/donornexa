# Transactional audit writer (Issue #14)

`AuditService.record(entityType, entityId, action, oldStatus, newStatus,
actorUserId, ipAddress)` is the sole application entry point for audit writes.
It inserts into the existing `audit_logs` table with a parameterized JDBC
statement and an `occurred_at` timestamp from the injected server `Clock`.
No new migration, controller, workflow endpoint or authentication is added.

## Calling contract

Call the Spring-managed service from an existing transactional workflow:

```java
@Transactional
public void cancelRequest(...) {
    // Load/lock the persisted request and check authorization/lifecycle rules.
    String oldStatus = request.getStatus();
    // Persist the CANCELLED status in the same transaction.
    auditService.record("BLOOD_REQUEST", request.getId(), "CANCEL",
            oldStatus, "CANCELLED", authenticatedUserId, remoteAddress);
}
```

This is an integration example, not a cancellation endpoint delivered here.
The calling workflow owns reading canonical persisted status, authorization,
locking and status changes. Ignore any client-supplied old status. The generic
writer receives trusted server values; it cannot independently reconstruct the
previous state of every entity. Never pass DTOs, phone numbers, email addresses
or patient/contact details into old/new status fields, including REVEAL events.

Entity names demonstrated by the integration tests are BLOOD_REQUEST,
REQUEST_MATCH, DONATION and VERIFICATION. `entity_id` holds the record ID in
each corresponding table (verification uses the hospital ID). BLOOD_REQUEST
events also fill the legacy `blood_request_id`; other events leave it null.
Actions such as CREATE, CANCEL, ACCEPT, EXPIRE, COMPLETE, VERIFY and REVEAL
describe the workflow operation. Creation has a null old status.

For HTTP workflows, pass the authenticated user ID resolved by security and
the server-observed remote address. Do not trust a payload user ID or blindly
copy X-Forwarded-For. Authentication and each workflow's call site belong to
their respective issues.

## SYSTEM convention

Background jobs pass null for both actorUserId and ipAddress. A null actor is
the SYSTEM convention; passing an IP for a SYSTEM event is rejected rather
than inventing a caller address. No sentinel user or fake IP is inserted.

The existing schema also SET NULLs actor IDs when an account is deleted, so a
null actor alone cannot distinguish SYSTEM from a deleted account. Display
"SYSTEM / deleted actor" in generic historical views; a scheduled EXPIRE event
with a null actor has the documented SYSTEM meaning. Preserving a separate
actor-kind/snapshot after deletion would require a future schema change.

## Transaction guarantee

The method uses `Propagation.MANDATORY`: standalone audit calls are rejected.
It must join the caller's transaction and does not commit, run asynchronously,
or open an independent transaction. JdbcTemplate uses the same datasource and
transaction connection as the existing JpaTransactionManager.

The insert executes immediately. A later workflow failure rolls it back.
An insert failure propagates and marks the transaction rollback-only, even if
the workflow catches the exception. Never suppress audit failures to claim a
successful status change or reveal private data.

## Reading for future admin screens

Use a LEFT JOIN so scheduled events and rows whose actor was deleted remain
visible. The SQL can be run on a disposable database/H2 console; it does not
create a public audit endpoint:

```sql
SELECT a.id, a.entity, a.entity_id, a.action, a.old_value, a.new_value,
       a.actor_user_id,
       COALESCE(u.name, u.email, 'SYSTEM / deleted actor') AS actor,
       a.ip_address, a.occurred_at
FROM audit_logs a
LEFT JOIN users u ON u.id = a.actor_user_id
ORDER BY a.occurred_at DESC, a.id DESC;
```

An admin query/API must be protected when delivered in the admin issues.

## Testing now

From backend, run `bash mvnw test -Dtest=AuditServiceIntegrationTest` or the full
`bash mvnw test`. The fixture workflows are test-only Spring services operating
on real disposable H2 tables; none is wrapped in an outer rollback test
transaction. Post-call assertions read through a new transaction.

Coverage: exactly one complete row, fixed server timestamp and IPv6 address,
persisted old state despite misleading input, all four entity types, SYSTEM
expiry and LEFT JOIN visibility, null creation state, physical insert followed
by failure, insert failure, caught insert failure, standalone-call rejection
and invalid SYSTEM IP rejection. SQL/database inspection alone will not call
AuditService automatically. Postman verification becomes possible when future
workflow endpoints call this writer.
