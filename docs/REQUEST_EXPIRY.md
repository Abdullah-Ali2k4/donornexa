# Automatic request expiry (Issue #13)

`RequestExpiryScheduler` runs every five minutes and delegates to the
transactional `RequestExpiryService`. The scheduler has no repository access.

For every `OPEN` request whose `expires_at` has arrived, the service takes the
same request-row lock used by donor acceptance, re-checks its status and
deadline, and then atomically:

- changes the request to `EXPIRED`;
- changes its remaining `PENDING` matches to `NO_RESPONSE`;
- preserves `ACCEPTED`, `DECLINED`, `COMPLETED` and other resolved matches; and
- writes system audit entries with no actor or IP address.

Accepted matches are no longer active reservations once their parent request is
terminal, but their `ACCEPTED` status remains as truthful response history.
Repeating the sweep changes nothing because only `OPEN` requests are selected.
Any failure rolls back request, match and audit changes together.

The defaults are a five-minute fixed rate and five-minute initial delay. They
can be overridden for operations without changing code:

```properties
donornexa.expiry.fixed-rate-ms=300000
donornexa.expiry.initial-delay-ms=300000
```
