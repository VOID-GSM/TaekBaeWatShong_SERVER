# TaekBaeWatShong (택배왔숑) — Product Specification

> Source: product brief from the VOID team, 2026-09-10. This document is the authoritative product description for the server. When code and this document disagree, that is a finding — see [IMPLEMENTATION-STATUS.md](IMPLEMENTATION-STATUS.md).

## Purpose

A parcel management service for a school, built to **prevent parcels from being left unattended or lost**. Students and teachers order parcels to the school; parcels accumulate on shelves in a storage area; without tracking, they sit unclaimed for days or disappear entirely. The service makes every parcel's location, arrival time, and owner visible, and applies social pressure to unclaimed parcels.

Built by **VOID** (GSM). Organization: `VOID-GSM`.

## Two applications

| App | Users |
|-----|-------|
| **Admin** | One 학생생활안전부 teacher, 학생회 학생생활안전부 students, the VOID team, and **delivery drivers** (택배 기사님) |
| **Client** | Every teacher and student at the school who orders parcels |

Both are separate frontends against this one server. They already have separate OAuth redirect targets: `app.oauth2.redirect-uri` (client, default port 3000) and `app.oauth2.admin-redirect-uri` (admin, default port 3001).

A third client, the **parcel-locker kiosk** (택배함 키오스크), is a device rather than an app for people — see [Parcel-locker kiosk](#parcel-locker-kiosk-택배함-키오스크).

## Authentication

**All login is Google OAuth.** Signup collects different fields per role:

| Role | Signup fields |
|------|--------------|
| Student (Client) | name, **student number (학번)** |
| Teacher (Client) | name |
| Admin | name |

The user picks "teacher or student" during Client signup. Roles map to the existing `Role` enum: `STUDENT`, `TEACHER`, `ADMIN`.

## Storage zones

Two three-tier shelves in the storage area, six zones total:

```
   Shelf 1 (left)        Shelf 2 (right)
  ┌──────────────┐      ┌──────────────┐
  │      A       │ top  │      D       │ top
  ├──────────────┤      ├──────────────┤
  │      B       │ mid  │      E       │ mid
  ├──────────────┤      ├──────────────┤
  │      C       │ btm  │      F       │ btm
  └──────────────┘      └──────────────┘
```

This matches the `Zone` enum's `description` values exactly (`A("1번 선반 - 1단 (상단)")` … `F("2번 선반 - 3단 (하단)")`). A zone map is shown in both apps.

## Client application

### Parcel registration

The user enters:

- Invoice number (운송장 번호) — required
- Delivery carrier (택배사) — required
- Product name / alias (상품명) — **optional**, a name of the user's choosing

When the alias is omitted, the parcel falls back to a default label rather than being nameless.

### Main page — my parcels

Each registered parcel shows:

| Field | Notes |
|-------|-------|
| Invoice number | |
| **Current delivery progress stage** (배송 진행단계) | From the carrier tracking API — finer-grained than arrived/not-arrived |
| Arrival state | Arrived → arrival time + **live count-up timer** since arrival. Not arrived → no timestamp |
| Product name | user-chosen alias, else the default product name |

Also on the main page:

- **Zone map** — how many parcels sit in each of the six zones (A–F)
- **Unclaimed parcels TOP 3** (가져가지 않은 택배 TOP3) — rank, owner name, elapsed time. A parcel enters this list once it has been left **more than 1 day** after arrival; its owner is then treated as a 방치자 (neglector)

### Parcel pickup (택배 회수)

Pickup happens at the [parcel-locker kiosk](#parcel-locker-kiosk-택배함-키오스크). The pickup screen shows the person's **personal pickup QR**; they show it to the kiosk, then scan the barcode of the parcel they took out.

> The original brief had the pickup screen open a barcode scan view in the app. The Client app no longer does this; `PATCH /parcel/claim`, which that flow used, still exists but no app calls it.

- The QR is valid for **5 minutes** and works **once**. Issuing a new one replaces the old one, so taking several parcels needs a new QR for each. The app fetches a new QR on its own while the screen is open.
- The owner may name **one delegate** (대리 수령인) per parcel, from the parcel card's '대리 수령인 지정' link — a friend who picks it up with their own QR. The delegate sees these parcels under '부탁받은 택배' and can decline. The delegate is notified when named, and the owner is notified when the delegate picks it up.
- Delegate search matches part of a name (two characters or more) or a whole student number, and shows grade and class rather than the student number. People who blocked each other in chat do not appear.

### Lost-parcel report (분실 신고)

Tapping one's own parcel opens a report form:

- Expected time of loss (분실 예상 시각)
- Description (내용)

### 1:1 chat

A Client user can start a 1:1 chat with an admin. Admins see incoming chat requests.

### Notifications

Push notifications on parcel state changes:

| Trigger | Notification |
|---------|-------------|
| Parcel registered | confirmation |
| Parcel arrived | arrival notice |
| Zone assigned | where it is stored |
| Parcel picked up | confirmation |
| **Parcel left unclaimed** | reminder to collect it, **including the number of days elapsed** |

## Admin application

### Main page — all parcels

Three sections:

| Section | Fields shown |
|---------|-------------|
| **Arrived** (도착한 택배) | invoice, orderer name, arrival time, **count-up timer** |
| **Not arrived** (도착하지 않은 택배) | invoice, orderer name |
| **Picked up** (가져간 택배) | invoice, orderer name |

**Picked-up parcels remain on the page for 3 days only,** then drop off.

Also shown: parcels grouped by zone, and the **unclaimed TOP 3** (방치자 TOP3).

### Lost-report list

One row per report:

- Reporter name
- Student number — or "선생님" when the reporter is a teacher
- Invoice number
- Product name
- Expected time of loss
- Description

An admin can start a 1:1 chat from a report, and can also see chat requests initiated by students.

> **Removed from the Admin app** (VOID-GSM/TaekBaeWatShong_APP#118). The two pages below were in the original brief; the Admin app no longer has them. Arrival now comes from the kiosk scan and from carrier tracking. The server APIs (`PATCH /parcel/complete`, `PATCH /parcel/complete/bulk`, `POST /qr`, `POST /qr/scan`) remain.

### Parcel scan page — used by delivery drivers

A page operated by delivery drivers with a **physical barcode scanner** (an off-the-shelf retail scanner). Scanning a parcel's barcode marks it arrived and fires the arrival notification to its owner.

### Driver QR pages

- **QR generation** — produces a QR code identifying a delivery driver
- **QR recognition** — scanning a driver's QR opens that driver's parcel list:

| Field |
|-------|
| Orderer name |
| Product name |
| Invoice number |
| Progress stage |
| "Complete" button |

This page exists so a driver can **mark many parcels arrived at once** rather than scanning each individually.

## Parcel-locker kiosk (택배함 키오스크)

A Raspberry Pi kiosk with a barcode scanner and a camera sits at the parcel locker. It signs in with a **dedicated kiosk account** — an admin whose admin type is KIOSK — not with a person's admin account. The account is stored on the device, so it may use only the kiosk's own functions.

### Barcode scan

The kiosk does not know a parcel's state, so one scan does whatever the state calls for:

| Parcel state | Result of a scan |
|--------------|------------------|
| Not arrived | marks it arrived and records the zone |
| Arrived from the carrier's tracking, but not yet scanned on site | records the first on-site scan and the zone |
| Arrived and already scanned | asks for the pickup QR; with the QR of the owner or the owner's delegate, marks it picked up and records **who took it** |
| Picked up | rejected — already picked up |

A repeated arrival scan never turns into a pickup, because pickup always needs a QR.

### Person sessions (사람 세션)

The kiosk account only proves that a request comes from a registered kiosk. **Who** is working at it right now is a separate, short-lived **session**, opened by scanning that person's QR. A person's own login token never reaches the kiosk.

| Session | Opened by | What it allows |
|---------|-----------|----------------|
| Driver | the driver's QR (issued by `POST /qr`; the Admin app no longer issues or scans it) | mark many parcels arrived at once; each parcel records **which driver brought it** |
| Pickup | the person's pickup QR (single use — scanning it uses it up) | list the arrived parcels that person may take (their own and those delegated to them) and pick up several at once |

- A session lasts **3 minutes and is extended on every request**. Ending it explicitly is always allowed, even if it already expired.
- A session works only on the kiosk that opened it, and a kiosk holds **one session at a time** — scanning a new QR ends the previous person's session.
- The pickup list shows only the **last 4 digits** of each invoice number, because others can see the screen.
- Bulk arrival and bulk pickup report a result per parcel: the rest are still processed when one fails.
- The single barcode scan above keeps working without a session.

학생생활안전부 admins can list kiosk accounts and **deactivate** one (lost or replaced device). Deactivation ends the account's refresh tokens and open sessions; an access token already issued stops working on its next request.

### Missed-scan alerts (미스캔 의심 기록)

When the camera sees someone take a parcel without scanning it, the kiosk uploads **one photo and the time it was taken**. 학생생활안전부 admins review these through `GET /parcel/kiosk/alerts`; the Admin app has no screen for them yet.

- **Retention: 7 days** from the time the photo was taken; older alerts and photos are deleted automatically. The kiosk deletes its own copy after 7 days as well.
- **Only 학생생활안전부 admins can view them** — not drivers, students, or teachers. The kiosk can upload but not view.
- Users must be told about the recording and retention in the apps' terms and privacy policy. **This is not done yet:** the apps' shared terms and privacy policy do not mention the kiosk camera. The privacy policy only says the phone camera is used for scanning and nothing is stored.

## Business rules worth stating precisely

These are the rules the server must enforce; they are the ones most likely to be assumed rather than implemented.

1. **Neglect threshold: 1 day after arrival, where a day is 24 elapsed hours, not a calendar date** (#135). A parcel arriving at 23:50 on day 1 is still at 0 days at 08:00 on day 2, and becomes 1 day unclaimed — and neglected — at 23:50 on day 2. The same count drives the unclaimed reminder, `unclaimedDays`, `isOverdue`, and the TOP 3.
2. **Picked-up retention: 3 days.** Claimed parcels disappear from admin and client lists 3 days after pickup. They are *filtered*, not deleted — the row stays for audit.
3. **The count-up timer is client-side.** The server supplies `arrivedAt`; the frontend renders the running clock. The server must not try to push per-second updates.
4. **TOP 3 is a ranking, not a filter.** It shows the three longest-neglected parcels, so it needs an ordering by neglect duration, not merely a "neglected = true" flag.
5. **An unclaimed reminder repeats with a day count,** so notification state must record what has already been sent to avoid duplicate reminders on the same day.
6. **A parcel belongs to exactly one owner,** and only that owner may report it lost. Pickup is limited to the owner and the one delegate the owner names; at the kiosk, that is proven by the person's pickup QR. Admins may view all parcels but cannot pick one up on someone's behalf.
7. **Missed-scan alerts are kept for 7 days from when the photo was taken,** not from when the server received it, and only 학생생활안전부 admins may view them.

## Open product questions

Points the brief does not settle. They need answers before the corresponding endpoints can be specified.

1. **Delivery progress stages** — what is the stage vocabulary, and does it come verbatim from the carrier API or map onto a fixed internal enum?
2. ~~**Neglect boundary**~~ — settled in #135: elapsed 24-hour periods since arrival. The reminder used to count calendar dates while `isOverdue` and the TOP 3 counted 24 hours; all of them now use `Parcel.unclaimedDays(now)`.
3. **Double pickup** — is scanning an already-picked-up parcel an error (409) or idempotent?
4. **Lost report lifecycle** — does a report have a status (received / investigating / resolved), or is it a flat list?
5. **Driver identity** — is a driver a `User` with a new role, or a separate entity? The brief lists drivers as Admin-app users but they never log in with Google; they are identified by QR.
6. **Chat delivery** — polling, SSE, or WebSocket? The current stack has none of these configured.
7. **Notification transport** — web push, FCM, or in-app only? No dependency for any of these exists yet.
8. **Zone assignment** — who assigns a zone, and when? The current API allows an admin to set it manually and to set it during arrival scanning.
9. **Kiosk clock tolerance** — the server rejects a missed-scan photo time more than 5 minutes in the future, because a Raspberry Pi has no battery-backed clock before NTP sync. The 5-minute tolerance, and rejecting at all, were assumptions in #80, not requirements.
10. **On-site camera notice** — whether a notice must be posted at the locker in addition to the signup terms. To be confirmed with the school (#74).
11. ~~**Kiosk retransmission**~~ — settled in #114: the kiosk sends its own `eventId` per alert, and a resend with the same id returns the stored alert instead of creating a duplicate.
12. **Driver QR issuance is open to all students** (#118), and the driver name and carrier are free text, so anyone can make a QR for a driver who does not exist and open a driver session with it. Who issued a QR is not recorded.
13. **Kiosk session lengths** — the 3-minute session and the 5-minute pickup QR were assumptions in #117; the kiosk request proposed 60 seconds for the QR.
