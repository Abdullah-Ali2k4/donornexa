# Hospital onboarding

Hospital registration is public but CSRF-protected. New accounts can sign in immediately, while hospital-only blood-request operations remain blocked until an administrator changes the hospital's verification status from `PENDING` to `VERIFIED`.

## Register with Postman

1. Send `GET /api/csrf` and keep Postman's `JSESSIONID` cookie.
2. Create `POST /api/hospitals/register` using **Body → form-data**.
3. Add the returned CSRF token using the response's `headerName`.
4. Add text fields `email`, `password`, `name`, `cityId`, `phone`, and `licenceNo`.
5. Add `licence` as a **File** field containing a readable PDF no larger than 2 MB.

Successful registration returns `201 Created`. Values submitted for `role`, `active`, `verificationStatus`, or `trustScore` are ignored; the server creates an active `HOSPITAL` account with `PENDING` status and a trust score of 100.

## Sign in and download

Sign in through `POST /api/login` using `email` and `password` as `x-www-form-urlencoded` fields. Fetch a fresh CSRF token after login.

- The owning hospital downloads its licence from `GET /api/hospitals/me/licence`.
- An administrator downloads one from `GET /api/admin/hospitals/{hospitalId}/licence`.

Licence files are attachments, are never exposed through a public static URL, and are stored under `./data/uploads/licences` by default. Set `DONORNEXA_STORAGE_ROOT` to use another external storage directory.
