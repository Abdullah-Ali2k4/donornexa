# Donor self-service (Issue #31)

All routes require an authenticated `DONOR` session. State-changing requests
also require the session's current CSRF token.

| Route | Purpose |
|---|---|
| `GET /api/donors/me` | Read the signed-in donor's profile and cooldown state |
| `PATCH /api/donors/me/availability` | Set availability with `{ "available": true }` or `false` |
| `GET /api/donors/me/donations` | Read completed donation history and earned badges |
| `PUT /api/donors/me/photo` | Replace the private profile photo using multipart field `photo` |
| `GET /api/donors/me/photo` | Read the signed-in donor's private photo |

`eligibleAgainOn` is `lastDonationDate` plus the configured
`donornexa.eligibility.cooldown-days`; it is `null` when the donor has never
donated. `cooldownEligible` reports whether that date has arrived. Donation
badges are awarded at 1, 5 and 10 completed donation records.

Photos must be readable JPEG or PNG images no larger than 2 MB. The filename,
declared MIME type and actual image format must agree. Files receive generated
names under the configured storage root, are deleted if the database transaction
rolls back, and the previous photo is deleted only after a replacement commits.
There is deliberately no public or ID-based photo route.

## Postman flow

1. Log in and refresh `GET /api/csrf` as described in `SECURITY.md`.
2. Call `GET /api/donors/me` or `GET /api/donors/me/donations` normally.
3. For availability, send JSON to `PATCH /api/donors/me/availability` with the
   current CSRF header.
4. For a photo, use Body → form-data, add a File field named `photo`, select a
   JPG/JPEG/PNG, and send `PUT /api/donors/me/photo` with the CSRF header.
5. Call `GET /api/donors/me/photo` using the same session to retrieve it.
