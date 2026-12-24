# Implementation Status — spec vs. code

Feature-by-feature map of [PRODUCT.md](PRODUCT.md) against `develop`. The kiosk rows and the defect list were re-verified against source on 2026-12-21; the API table, the Client and Admin tables and "What blocks what" on 2026-12-22.

Legend: **DONE** works as specified · **PARTIAL** exists but incomplete or diverging · **MISSING** no code

## Existing API surface

Parcel, kiosk, driver QR, auth and user endpoints, plus kiosk account management. Chat, report, notification, chatbot and admin invite-code endpoints are not listed here yet — Swagger UI (`/swagger-ui.html`) is the complete list.

| Verb | Path | Access | Purpose |
|------|------|--------|---------|
| POST | `/parcel` | authenticated | register a parcel |
| GET | `/parcel` | ADMIN with `adminType` STAFF | all parcels, optional `?status=` |
| GET | `/parcel/me` | authenticated | my parcels, optional `?status=` |
| PATCH | `/parcel/complete` | ADMIN with `adminType` STAFF | arrival scan by invoice number |
| PATCH | `/parcel/complete/bulk` | ADMIN with `adminType` STAFF | arrive up to 50 invoices at once with the single-scan rules; failures are skipped and returned in `failed` |
| POST | `/qr` | ADMIN or STUDENT (not KIOSK) | register a driver and issue its QR (`qrImageUrl` is a PNG data URL); every call creates a new driver and token |
| POST | `/qr/scan` | ADMIN (any `adminType` except KIOSK) | record a driver QR scan with the scanning admin; each scan is a separate record |
| GET | `/qr/{driverId}/parcels` | ADMIN with `adminType` STAFF | parcels needing an arrival scan (PENDING, or carrier-arrived and not yet scanned) from the driver's carrier — matched by carrier, not by driver |
| GET | `/parcel/zone` | ADMIN with `adminType` STAFF | parcels grouped by zone, optional `?zone=` |
| GET | `/parcel/zone/summary` | authenticated | ARRIVED parcel count per zone, always A–F in order (0 for an empty zone); no parcel details, unassigned parcels not counted |
| GET | `/parcel/unclaimed/ranking` | authenticated | up to 3 ARRIVED parcels left 24 hours or more since `arrivedAt`, oldest first; owner name, zone and server-computed `elapsedSeconds` |
| PATCH | `/parcel/{parcelId}/zone` | ADMIN with `adminType` STAFF | reassign zone |
| PATCH | `/parcel/claim` | authenticated + owner | pickup scan by invoice number |
| PATCH | `/parcel/kiosk/scan` | ADMIN with `adminType` KIOSK or STAFF | kiosk scan: PENDING → ARRIVED; first scan of a carrier-arrived parcel records the scan and zone; ARRIVED → CLAIMED only with the QR token of the owner or the owner's delegate, recorded in `claimedBy` |
| POST | `/parcel/kiosk/alerts` | ADMIN with `adminType` KIOSK or STAFF | upload a missed-scan alert: `multipart/form-data` with `image` (JPEG, ≤ 2MB), `occurredAt` (KST, no offset) and optional `eventId` → 201 `{ "id" }`, or 200 with the stored id when the `eventId` was already received |
| GET | `/parcel/kiosk/alerts` | ADMIN with `adminType` STAFF | alerts from the last 7 days, newest first, without photos |
| GET | `/parcel/kiosk/alerts/{alertId}/image` | ADMIN with `adminType` STAFF | the alert's photo (`image/jpeg`); 404 once older than 7 days |
| POST | `/parcel/kiosk/driver/scan` | ADMIN with `adminType` KIOSK | check a driver QR (same rule as `POST /qr/scan`, logged with the kiosk as scanner) and open a DRIVER session → `sessionToken`, `expiresAt`, `driver` |
| PATCH | `/parcel/kiosk/arrive` | ADMIN with `adminType` KIOSK + DRIVER session (`X-Kiosk-Session`) | arrive up to 50 invoices with the single-scan rules, recording the session's driver in `parcels.arrived_by_driver_id`; per-item `failed` |
| POST | `/parcel/kiosk/claimer/scan` | ADMIN with `adminType` KIOSK | use up a pickup QR and open a CLAIMER session → `sessionToken`, `expiresAt`, `claimer`, `claimableCount` |
| GET | `/parcel/kiosk/claimable` | ADMIN with `adminType` KIOSK + CLAIMER session | ARRIVED parcels the session's person owns or is delegate of; invoice masked to the last 4 digits |
| PATCH | `/parcel/kiosk/claim` | ADMIN with `adminType` KIOSK + CLAIMER session | pick up 1–50 parcels by id under row locks, `claimedBy` recorded; per-item `claimed` / `failed` |
| DELETE | `/parcel/kiosk/session` | ADMIN with `adminType` KIOSK | end the session in `X-Kiosk-Session`; 204 even if it is already gone |
| GET | `/admin/kiosks` | ADMIN with `adminType` STAFF | kiosk accounts |
| DELETE | `/admin/kiosks/{userId}` | ADMIN with `adminType` STAFF | deactivate a kiosk account (withdrawal), revoking its refresh tokens and sessions; 404 if not an active kiosk |
| GET | `/admin/local-accounts` | ADMIN with `adminType` STAFF | find an active email-signup (LOCAL) account by exact `?email=` → `accounts` (0 or 1: `userId`, `email`, `name`, `role`); social and withdrawn accounts are not listed |
| DELETE | `/admin/local-accounts/{userId}` | ADMIN with `adminType` STAFF | deactivate a LOCAL account through the normal withdrawal (refresh tokens revoked, email replaced, so the owner of the address can then sign in with a social login as a new account); 404 if not an active LOCAL account, 409 for the caller, any ADMIN account, or an account with an ARRIVED parcel (#144) |
| POST | `/parcel/claim-qr` | STUDENT, TEACHER, ADMIN (not KIOSK) | issue my pickup QR, valid 5 minutes, single use, replaces the old one |
| GET | `/parcel/delegate/candidates` | STUDENT, TEACHER, ADMIN STAFF only (not DRIVER, untyped ADMIN, KIOSK) | search people by `?keyword=` to delegate pickup to |
| GET | `/parcel/delegated` | STUDENT, TEACHER, ADMIN (not KIOSK) | uncollected parcels others delegated to me |
| PATCH | `/parcel/{parcelId}` | STUDENT, TEACHER, ADMIN (not KIOSK) + owner | change the alias only; invoice number and carrier are fixed (delete and re-register) |
| DELETE | `/parcel/{parcelId}` | STUDENT, TEACHER, ADMIN (not KIOSK) + owner | delete a mistaken registration — PENDING, or ARRIVED via the carrier only and not yet scanned or zoned (`isAwaitingScan && zone == null`, #156); an ARRIVED parcel that was scanned or zoned is 409, as is any picked-up parcel (a PENDING parcel stays deletable even with a zone), and so is a parcel with a lost report; deletes the parcel's notifications first |
| PATCH / DELETE | `/parcel/{parcelId}/delegate` | parcel owner | set / clear the one delegate who may pick it up |
| DELETE | `/parcel/{parcelId}/delegate/me` | the delegate | decline a delegation |
| GET | `/api/users/me` | authenticated | current user |
| DELETE | `/api/users/me` | authenticated | withdraw my account → 204; 409 with an arrived uncollected parcel, as the last admin, or as the invite-code-issuing first admin |
| GET | `/auth/login?role=` | public | start Google OAuth (client) |
| GET | `/auth/admin/login?provider=` | public | start social login (admin) — `google`, `datagsm`, or `apple` (Sign in with Apple is admin-only; `/auth/login?provider=apple` is 400) |
| GET | `/auth/token?code=` | public | exchange one-time code for JWT + refresh token |
| POST | `/auth/refresh` | public | rotate refresh token, issue new JWT (30일 슬라이딩, 30초 유예, 재사용 시 family 폐기) |
| POST | `/auth/logout` | public | revoke the refresh token family (always 204) |
| POST | `/auth/email/verification` | public | send a 6-digit signup code by mail (valid 5 min; per email 1/min and 5/day, plus per-IP hourly and service-wide daily caps → 429; 409 if the email is already registered, 503 if mail is not configured). The mail is sent after the send record commits |
| POST | `/auth/email/verification/confirm` | public | confirm the code (5 wrong tries burn it) → 200 `{signUpToken, expiresInSeconds}`; signup must follow within 30 min. Resending does not undo a finished verification |
| POST | `/auth/email/{signup,login}` | public | email/password auth; signup requires `verificationToken` (the `signUpToken` from confirm) for the exact same email |
| POST | `/auth/email/admin/{signup,login}` | public | email/password auth (admin) |

## Client

| Feature | Status | Notes |
|---------|--------|-------|
| Google OAuth login | **DONE** | separate client/admin redirect URIs already configured |
| Signup: student vs. teacher choice | **PARTIAL** | `role` is passed on `/auth/login?role=`, but no name/number collection step |
| Signup: student number (학번) | **PARTIAL** | `User.studentNumber` (nullable) is filled by DataGSM login and by email signup, where a STUDENT must send 4 digits. Google login collects none, so a student who signed up with Google has no number |
| Register parcel (invoice + carrier + optional alias) | **DONE** | `POST /parcel`; alias falls back to `user.name`. An invoice the carrier already reports as delivered (a parcel registered after it reached the school) is accepted in the same state the tracking scheduler gives a carrier-arrived parcel — ARRIVED, `arrivalSource = CARRIER`, awaiting its first scan — and also gets the `ARRIVED` notification (#133). Until its first kiosk scan or a zone assignment the owner can still delete it, so an invoice already delivered elsewhere (e.g. to home) can be removed (#156) |
| My parcel list | **DONE** | `GET /parcel/me` |
| — invoice number | **DONE** | |
| — arrival state + `arrivedAt` | **DONE** | count-up is rendered client-side from `arrivedAt` |
| — product name | **DONE** | `alias` |
| — **delivery progress stage** | **DONE** | `ParcelResponse.deliveryStage`, polled from SmartTaekbae by `ParcelTrackingScheduler` |
| Zone map with per-zone counts | **DONE** | `GET /parcel/zone/summary` gives every logged-in user the ARRIVED count per zone A–F (`GET /parcel/zone`, with parcel details, is STAFF only). No endpoint serves a zone map image; the unused `ParcelZoneMapResponse` was deleted (#152) |
| Unclaimed TOP 3 | **DONE** | `GET /parcel/unclaimed/ranking` — ARRIVED parcels left 24 hours or more (`Parcel.OVERDUE_HOURS`), oldest first, at most 3 |
| Pickup by barcode scan | **DONE** | `PATCH /parcel/claim` by invoice number, with ownership check |
| Lost report | **DONE** | `report` aggregate: `POST /report` for one's own parcel only (one report per parcel, 409 on a repeat), `GET /report/me`, `GET /report/{reportId}` |
| 1:1 chat | **DONE** | REST `/chat/**` + realtime STOMP push (`/ws-chat`, `/user/queue/chat`) + Expo device push to the recipient, not stored in the notification list (#84). See `docs/CHAT-REALTIME.md` |
| Notifications | **DONE** | `notification` aggregate persists every notification; `ParcelEventListener` (async, after commit) covers registered, arrived, zone assigned, picked up and delegated, `UnclaimedReminderScheduler` sends the day-count reminder (1, 3 and 5 days by default, counted in 24-hour periods since arrival like `isOverdue`, every hour from 08:00 to 20:00) without repeats, and report events notify both sides. `PushNotificationListener` delivers each one as an Expo push. List, read, delete, device token and settings under `/notification` |

## Admin

| Feature | Status | Notes |
|---------|--------|-------|
| Google OAuth login, admin invite code | **DONE** | gated by DB role + 초대 코드 (`POST /admin/invite-codes`, 발급 시 정한 인원(기본 1명, 최대 20명)까지 사용, 24시간 뒤 만료). 첫 관리자는 `app.admin.bootstrap-email` 고정값 — 소셜 로그인에만, DB에 관리자가 0명일 때만 적용. 초대 코드 발급은 첫 관리자 계정만 가능 |
| All-parcel list split by state | **DONE** | `GET /parcel?status=` |
| — arrived: invoice, orderer, arrival time | **DONE** | `ParcelResponse` carries `ownerName` |
| — not arrived: invoice, orderer | **DONE** | |
| — picked up: invoice, orderer | **DONE** | |
| 3-day retention for picked-up parcels | **DONE** | `findClaimedParcelsWithinThreeDays`; filtered, not deleted |
| Parcels by zone | **DONE** | `GET /parcel/zone` |
| Zone assignment | **DONE** | `PATCH /parcel/{id}/zone`, and optionally during arrival scan |
| Unclaimed TOP 3 | **DONE** | same `GET /parcel/unclaimed/ranking` as the Client |
| Lost-report list | **DONE** | `GET /report` (STAFF, optional `?progress=`) with reporter name, student number or role, invoice, alias, expected loss time and content; `PATCH /report/{reportId}/progress`, `POST /report/{reportId}/chat` |
| 1:1 chat (both directions) | **DONE** | driver ↔ student/teacher; student ↔ teacher when both use DataGSM |
| Driver scan page (physical scanner) | **DONE** | `PATCH /parcel/complete` — a hardware scanner just types the invoice number |
| Arrival notification on scan | **DONE** | an arrival scan of a PENDING parcel publishes `ParcelArrivedEvent`, which stores an `ARRIVED` notification and sends the push. A carrier-arrived parcel was already notified when the carrier reported delivery, so its first scan notifies only a zone change |
| Driver QR generation | **DONE** | `POST /qr` (ADMIN or STUDENT) registers a driver and returns its QR; who may issue is open product question 12 |
| Driver QR recognition → driver's parcel list | **PARTIAL** | `GET /qr/{driverId}/parcels`; no parcel→driver link, so every driver of the same carrier sees the same list (#83). STAFF only — a DRIVER account cannot open it |
| Bulk arrival from the driver list | **DONE** | `PATCH /parcel/complete/bulk`, partial success (#83) |

## Kiosk

| Feature | Status | Notes |
|---------|--------|-------|
| Dedicated kiosk account | **DONE** | ADMIN + `adminType` KIOSK gets only the `ADMIN_KIOSK` authority, no `ROLE_ADMIN` (`UserAuthorities`) |
| Barcode scan: arrival, first on-site scan, pickup | **DONE** | `PATCH /parcel/kiosk/scan`, state chosen by the server under a row lock |
| Personal pickup QR | **DONE** | `POST /parcel/claim-qr`, 5 minutes, single use, reissue replaces |
| Pickup delegation | **DONE** | one delegate per parcel; search, set, clear, decline; notifications on designation and proxy pickup |
| Missed-scan alerts | **DONE** | photo stored as `MEDIUMBLOB` in `kiosk_alert_images`; hourly cleanup (`kiosk.alert.cleanup-cron`) by `occurredAt` |
| Duplicate alert on retransmission | **DONE** | optional `eventId`, unique in `kiosk_alerts.event_id`; a resend returns the stored id with 200 (#103) |
| Kiosk limited to kiosk APIs | **DONE** | allow-list in `SecurityConfig`: a kiosk token passes only the kiosk APIs, `GET /api/users/me` and the public auth endpoints, everything else is 403 (#102) |
| Kiosk excluded from the last-admin check | **DONE** | `UserWithdrawalService` ignores KIOSK accounts when counting admins (#101) |
| Broken multipart body | **DONE** | `MultipartException` → 400 `{ "message" }`; oversize is still 413 (#104) |
| Person sessions | **DONE** | `kiosk_sessions` (SHA-256 of the token only), 3 minutes extended per request, bound to the opening kiosk, one per kiosk, expired rows deleted every 10 minutes (#107) |
| Driver session and bulk arrival with the driver recorded | **DONE** | `POST /parcel/kiosk/driver/scan`, `PATCH /parcel/kiosk/arrive` (#108, #109). Earlier arrivals and the single scan leave `arrivedByDriver` null |
| Pickup session and bulk pickup | **DONE** | `POST /parcel/kiosk/claimer/scan`, `GET /parcel/kiosk/claimable`, `PATCH /parcel/kiosk/claim` (#110) |
| Kiosk account list and deactivation | **DONE** | `GET /admin/kiosks`, `DELETE /admin/kiosks/{userId}` (#111) |
| Email-signup account cleanup | **DONE** | `GET /admin/local-accounts`, `DELETE /admin/local-accounts/{userId}` — email signup does not verify ownership, so a STAFF admin can clear a LOCAL account that blocks the social login of the same address (#144). Student/teacher email signup now verifies ownership with a mailed code; admin email signup still does not |
| Expired or missing token on any API | **DONE** | 401 `{ "message" }` instead of a 302 to `/login`; the OAuth login start and callback still redirect (#105) |

## What blocks what

The original dependency order for the missing work. Every item is now built; the list stays as a record.

1. ~~**`User.studentNumber`**~~ — done (nullable column, filled by DataGSM login and email signup; Google login leaves it null).
2. ~~**Unclaimed TOP 3**~~ — done (`GET /parcel/unclaimed/ranking`).
3. ~~**`report` aggregate**~~ — done (`/report`, with progress `RECEIVED` / `IN_PROGRESS` / `DONE` and a chat started from a report).
4. ~~**`notification` aggregate**~~ — done (persisted notifications, Expo push, `UnclaimedReminderScheduler`). `@EnableScheduling` is on `TaekBaeWatShongServerApplication`.
5. ~~**`driver` aggregate + QR**~~ — done (`Driver` is its own entity identified by a QR token, not a `User`; `POST /qr`, `POST /qr/scan`).
6. ~~**Bulk arrival**~~ — done (`PATCH /parcel/complete/bulk`, and at the kiosk `PATCH /parcel/kiosk/arrive`).
7. ~~**`chat` aggregate**~~ — done (STOMP over WebSocket, in-memory simple broker; swap to a relay broker before running more than one instance).
8. ~~**Delivery progress stages**~~ — done (`DeliveryStage`, mapped from the SmartTaekbae `level`).

## Defects and risks found in the current code

Concrete problems, not style. Each is worth a decision before building on top of it.

### 1. Invoices are accepted unverified when tracking is unavailable

`SmartTaekbaeTrackingService` returns `Unavailable` when `SMART_TAEKBAE_API_KEY` is blank, the carrier is not in `KnownDeliveryCompany`, or the API fails, and `registerParcel` then accepts the invoice. This is deliberate, so an outage does not block registration; the only trace is a log warning. Only error code 104 (400) rejects an invoice; a parcel the carrier already reports as delivered is registered as carrier-arrived (#133).

The call runs **outside** any transaction: `registerParcel` is `NOT_SUPPORTED`, runs the duplicate check in a short read-only transaction and the save and event publishing in a short write transaction, so a slow API (3s connect, 5s read) no longer holds a database connection (#151).

### ~~2. `@AuthenticationPrincipal` type mismatch~~ — resolved

Every controller now declares `@AuthenticationPrincipal user: User`, matching what `JwtAuthenticationFilter` sets. `UserPrincipal` is left only in the OAuth2 login path.

### ~~3. No global exception handler~~ — resolved

`GlobalExceptionHandler` (`@RestControllerAdvice`) maps each domain's sealed exception by its `status` property to a `{ "message": ... }` body.

### ~~4. No bean validation~~ — resolved

`spring-boot-starter-validation` is a dependency, controllers apply `@Valid` to request bodies that carry constraints, and `MethodArgumentNotValidException` becomes a 400 with the first field message. A blank invoice number is rejected with 400.

### ~~5. N+1 on every parcel list~~ — resolved

The parcel list queries in `ParcelRepository` load `owner`, `claimedBy` and `delegate` with `@EntityGraph`.

### ~~6. `ParcelZoneMapResponse` is dead code~~ — resolved

The unused DTO was deleted (#152). Zone labels come from the `Zone` enum's `description`; no endpoint serves a zone map image.

### 7. OAuth flow will not survive a second instance

`OneTimeAuthCodeStore` is an in-memory map with a 30-second TTL, and the login flow depends on an HTTP session while `SessionCreationPolicy.STATELESS` is configured. Running two instances breaks login. Fine for now; a deployment blocker later.

`OAuth2AuthenticationFailureHandler` passes the exception message to `?error=` only for the error codes our own code throws with a Korean guide message (`USER_FACING_ERROR_CODES`); any other failure gets a fixed message and `errorCode=oauth_failed`, and the original is only logged (#150). A new `OAuth2Error` code must be added to that set, or its message is replaced by the fixed one.

### ~~8. Effectively no tests~~ — resolved

`src/test` holds Mockito unit tests, slice tests that need no database (`SecurityConfigTest`, `WebSocketConfigTest`), and integration tests that boot the whole application against MySQL. See "Verification" in `AGENTS.md` for which ones run locally.

### ~~9. No CI~~ — resolved

`.github/workflows/ci-cd.yml` runs `ktlintCheck` and `./gradlew test` against MySQL 8.0 on pushes to and pull requests into `develop` or `main`. A pull request based on any other branch gets no CI.
