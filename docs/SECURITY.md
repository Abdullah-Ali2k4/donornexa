# Session security (Issue #4)

Accounts use their existing BCrypt password hashes. Login and donor registration
trim email addresses and lowercase them with `Locale.ROOT`; lookup remains
case-insensitive. Wrong passwords, missing accounts and inactive accounts all
receive the same `401 Invalid email or password` response. Passwords and hashes
are never included in account/profile responses.

## Routes and ownership

| Route | Access |
|---|---|
| GET `/`, `/login`, `/register`, `/favicon.ico`, `/css/**`, `/js/**`, `/images/**`, `/assets/**` | Public |
| GET `/api/csrf`, `/api/cities` | Public |
| POST `/api/donors`, `/api/hospitals/register` | Public, valid CSRF required |
| GET `/api/public/stats`, `/api/public/emergencies` | Public |
| POST `/api/login` | Form email/password, valid CSRF required |
| POST `/api/logout` | Valid CSRF required |
| GET `/api/me` | Authenticated; returns `userId`, `email`, `role` |
| GET/PUT `/api/donors/{id}` | DONOR, own profile only |
| GET/PATCH/PUT `/api/donors/me/**` | DONOR, signed-in donor self-service only |
| GET `/api/hospitals/me/licence` | HOSPITAL, own licence only |
| GET `/api/admin/hospitals/{id}/licence` | ADMIN |
| POST `/api/requests`, `/api/requests/{id}/close`, `/api/requests/{id}/cancel` | HOSPITAL with a VERIFIED hospital profile |
| POST `/api/requests/{id}/accept`, `/api/requests/{id}/decline` | DONOR |
| `/api/admin/**`, `/admin/**` | ADMIN |
| `/donor/**`, `/hospital/**` | Corresponding role |
| Everything else | Authenticated by default |

Future request routes above have authorization rules, not placeholder implementations.
Request workflows, admin verification actions and frontend pages remain separate
issues. `HospitalAccess` queries the existing hospital/user relationship and
verification status. PENDING/REJECTED hospitals may log in but cannot perform
request operations. Those operations will also need their own resource ownership
and state checks when implemented.

Donor reads/updates query by both donor ID and authenticated user ID. A missing
profile and another donor's profile both return the existing structured `404`.
ADMIN receives no implicit donor-profile access. Registration always creates an
active DONOR; extra `role`, `active` or `verificationStatus` inputs cannot override
server-owned values. Hospital registration likewise always creates an active
HOSPITAL account with PENDING verification and a trust score of 100. Licence
files are private and only available to their owner or an administrator.

## Sessions, CSRF and errors

Authentication uses a server session, with session ID migration on login. Old
session IDs no longer authenticate. Every authenticated request reloads account
existence, active status and role from the database. Deleted/blocked accounts
immediately lose their session and receive `401`; role changes take effect on
the next request. There is no HTTP Basic, remember-me, JWT or cross-origin setup.

CSRF tokens are stored in the session. GET `/api/csrf` returns `token`,
`headerName` and `parameterName` with `Cache-Control: no-store`. Send the returned
token using the returned header name on every state-changing request, including
login, logout and public registration. Retain the associated session cookie.
Fetch a fresh token **after login and after logout**, because authentication
changes clear the previous token. No JavaScript-readable CSRF cookie is used.
This follows Spring Security's [token endpoint pattern](https://docs.spring.io/spring-security/reference/7.1/servlet/exploits/csrf.html).

Missing/invalid CSRF produces `403`, even for an anonymous POST. With valid CSRF,
a protected request without authentication produces `401`. An authenticated
account lacking the role/verification produces `403`. API security failures use
`{status, error, message, path}`; protected browser pages receive small HTML
401/403 responses without exception details.

Session cookies are HttpOnly and SameSite=Lax. Local HTTP uses a non-Secure
cookie. Enable the `https` profile for Secure cookies when serving actual HTTPS;
this profile does not provision a TLS certificate or configure a reverse proxy.

## Postman walkthrough

Run from `backend` with `bash mvnw spring-boot:run`. Use
`http://localhost:9000` consistently so Postman's cookie jar retains JSESSIONID.
Do not select Basic or Bearer authorization.

1. GET `/api/csrf`. Keep the cookie and save `token` as `csrfToken` and
   `headerName` as `csrfHeader` in Postman variables. A post-response script is:

   ```javascript
   const csrf = pm.response.json();
   pm.environment.set("csrfToken", csrf.token);
   pm.environment.set("csrfHeader", csrf.headerName);
   ```

2. GET `/api/cities` to choose a city ID. POST `/api/donors` with
   `Content-Type: application/json` and header `{{csrfHeader}}: {{csrfToken}}`:

   ```json
   {
     "email": "donor@example.test",
     "password": "StrongPass123",
     "name": "Test Donor",
     "bloodGroup": "A+",
     "cityId": 1,
     "weightKg": 70,
     "dateOfBirth": "2000-01-01",
     "available": true
   }
   ```

   Expect `201`; retain `id` and `userId`. Use a unique email. Registration
   does not sign you in.

3. POST `/api/login`, Body → **x-www-form-urlencoded**: `email` and `password`.
   Include the same CSRF header. Expect `204` and an updated session cookie.
4. GET `/api/csrf` again and overwrite the saved token/header variables.
5. GET `/api/me` and GET `/api/donors/{yourDonorId}`. PUT that profile with
   JSON fields `bloodGroup`, `cityId`, `weightKg`, `dateOfBirth`, `available`
   and the fresh CSRF header. Expect `200`.
6. Another donor's profile returns `404`. A PUT without a valid token returns
   `403` and leaves the database unchanged. Donor calls to admin/hospital request
   operations return `403` even with valid CSRF.
7. POST `/api/logout` with the valid CSRF header. Expect `204` and cookie
   deletion. Subsequent GET `/api/me` returns `401`. Fetch `/api/csrf` again
   before another login or registration.

Previous anonymous profile GET/PUT requests now require login. A `401` or `403`
from those old requests is the new security contract, not a broken donor API.

## Local H2 console and verification

The console is disabled by default. For explicit local development only:

```bash
cd backend
bash mvnw spring-boot:run -Dspring-boot.run.profiles=dev
```

The `dev` profile binds to `127.0.0.1` and enables
`http://127.0.0.1:9000/h2-console/`. Use the configured datasource URL/credentials;
the console is direct database access, separate from application login. Do not
expose this profile on a network interface. Only console paths in this profile
have CSRF disabled and frames allowed from the same origin. The `https` profile
keeps the console disabled even if `dev` is also selected.

`cd backend && bash mvnw test` uses disposable in-memory H2 databases and real
BCrypt accounts. HTTP tests cover CSRF, login/logout, session migration,
ownership, role refresh, hospital verification, blocked/deleted accounts,
privilege-escalation attempts and cookie flags. Future protected operations use
test-only endpoints. Existing eligibility, migration and audit tests remain
included. No production credentials are seeded and no migration is changed.
