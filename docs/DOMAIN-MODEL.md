# Domain Model

The aggregates this server needs, what exists today, and the state machine that drives most of the product's behavior. Read [PRODUCT.md](PRODUCT.md) first for the feature context.

## Aggregates

| Aggregate | Package | Status |
|-----------|---------|--------|
| `parcel` | `domain/parcel/` | **exists** — the core of the product |
| `user` | `domain/user/` | **exists** — missing the student number |
| `report` (분실 신고) | — | **not built** |
| `chat` (1:1 채팅) | — | **not built** |
| `notification` (알림) | — | **not built** |
| `driver` (택배 기사 + QR) | — | **not built** |

Each new aggregate follows the `parcel` layout (`controller/`, `dto/request/`, `dto/response/`, `entity/`, `repository/`, `service/`) and gets a sealed exception class in `global/exception/`.

## Parcel — the central entity

`domain/parcel/entity/Parcel.kt`, table `parcels`.

| Field | Type | Notes |
|-------|------|-------|
| `id` | `Long = 0L` | identity |
| `deliveryCompany` | `String` | carrier, `val` |
| `invoiceNumber` | `String` | **unique**, `val` — the business key used by every scan path |
| `alias` | `String` | product name; defaults to the owner's name when the user omits it |
| `owner` | `User` | `@ManyToOne(LAZY)`, `val` |
| `zone` | `Zone?` | null until assigned |
| `status` | `ParcelStatus` | see state machine |
| `arrivedAt` | `LocalDateTime?` | set on arrival; drives the client count-up timer |
| `claimedAt` | `LocalDateTime?` | set on pickup; drives the 3-day retention filter |
| `delegate` | `User?` | `@ManyToOne(LAZY)`; the one person the owner allows to pick it up instead |
| `claimedBy` | `User?` | `@ManyToOne(LAZY)`; who actually took it — may differ from `owner` (kiosk proxy pickup). Null for pickups made before this column existed |
| `arrivedByDriver` | `Driver?` | `@ManyToOne(LAZY)`, column `arrived_by_driver_id`; the driver whose kiosk session scanned it in (`PATCH /parcel/kiosk/arrive`). Null for every other arrival path and for rows older than the column |
| `createdAt` | `LocalDateTime` | `updatable = false` |
| `deliveryStage` | `DeliveryStage?` | last stage polled from the carrier; responses use `currentDeliveryStage` |
| `arrivalSource` | `ArrivalSource?` | `SCAN` or `CARRIER`; null on rows that arrived before the column existed (all scans) |
| `currentDeliveryStage` | computed `DeliveryStage?` | `DELIVERED` once the parcel has left `PENDING`, otherwise `deliveryStage` |
| `unclaimedDays(now)` | computed `Int` | whole 24-hour periods since arrival on the server clock; 0 unless `ARRIVED`. Not stored |
| `elapsedSeconds(now)` | computed `Long?` | seconds since arrival on the server clock; null unless `ARRIVED` |
| `isOverdue(now)` | computed `Boolean` | `unclaimedDays(now)` ≥ `Parcel.OVERDUE_DAYS` (1), i.e. `elapsedSeconds` ≥ 24h |

`invoiceNumber` being unique is what makes the whole scanning flow work: both the driver scanner and the client pickup scanner look a parcel up by invoice number alone, with no other identifier.

### State machine

```
        register              arrival scan            pickup scan
  ─────────────────▶ PENDING ──────────────▶ ARRIVED ─────────────▶ CLAIMED
                                   │                                   │
                            sets arrivedAt                      sets claimedAt
                            (+ optional zone)                   (3-day retention starts)
```

Transitions are entity methods, each setting the status and its paired timestamp together:

| Method | Effect |
|--------|--------|
| `markAsArrived(zone?, driver?)` | `PENDING` only: `status = ARRIVED`, `arrivedAt = now()`, optionally assigns the zone, records the driver |
| `updateDeliveryStage(stage)` | `PENDING` only: stores the carrier stage; `DELIVERED` also sets `ARRIVED`, `arrivedAt`, and `arrivalSource = CARRIER` |
| `confirmArrivalByScan(zone?, driver?)` | first scan of a parcel that arrived via `CARRIER` (`isAwaitingScan`) only: assigns the zone, records the driver, keeps `arrivedAt` |
| `updateZone(zone)` | reassigns the zone without touching status |
| `markAsClaimed(claimer)` | `ARRIVED` only: `status = CLAIMED`, `claimedAt = now()`, `claimedBy = claimer` |

**The status transitions check their source state in the entity.** `markAsArrived()`, `confirmArrivalByScan()` and `markAsClaimed()` throw `ParcelException.InvalidStatus` (409) when the parcel is in the wrong state, and so do `checkDeletable()` (delete needs `PENDING`, or a carrier-arrived parcel before its first scan — `isAwaitingScan && zone == null`, #156) and `changeDelegate()` (refused once `CLAIMED`). `updateDeliveryStage()` is the exception: it is called by the tracking scheduler, so on a parcel that is no longer `PENDING` it returns `false` instead of throwing. `updateZone()` has no source state by design — a zone can be changed in any state. So a second `PATCH /parcel/claim` on a picked-up parcel is currently a 409 — that is the behavior in place for open product question #3 in PRODUCT.md (double pickup).

The spec's **delivery progress stage** (배송 진행단계) is a *second, finer* axis carried by `DeliveryStage`, not this enum. `ParcelStatus` tracks the parcel's lifecycle **at the school**; the progress stage tracks it **in the carrier's network** (집화 → 간선상차 → 배송출발 …). They are separate enums (`ParcelStatus`, `DeliveryStage`) with one link: whichever comes first, the arrival scan or the carrier reporting delivery, moves the parcel to `ARRIVED`. A scan wins even while the carrier still says "in transit".

### Zone

`enum class Zone(val description: String)` — `A`–`F`, each carrying a Korean shelf-position label matching the physical layout in PRODUCT.md. Nullable on the parcel until an admin assigns it.

## User

`domain/user/entity/User.kt`, table `users`.

| Field | Type | Notes |
|-------|------|-------|
| `id` | `Long?` | **nullable**, unlike `Parcel.id` |
| `email` | `String` | unique |
| `name` | `String` | |
| `provider` | `AuthProvider` | `GOOGLE` or `LOCAL` |
| `providerId` | `String?` | Google `sub` |
| `password` | `String?` | null for Google users |
| `role` | `Role` | `STUDENT`, `TEACHER`, `ADMIN` |

**Missing for the spec: `studentNumber` (학번).** Required at student signup and displayed on every lost-report row. It must be nullable, because teachers and admins have none — the lost-report list renders "선생님" in its place. Adding it as a nullable column is safe under `ddl-auto: update`; adding it as non-null is not.

Note the id asymmetry: `User.id` is `Long?` while `Parcel.id` is `Long`. Ownership comparisons (`parcel.owner.id != user.id`) therefore compare two nullable Longs — two nulls compare equal, which would read as "same owner". Persisted entities are never null here, but do not replicate the pattern where either side might be transient.

## Aggregates still to build

### report — 분실 신고

Fields implied by the admin list: reporter (→ `User`), the parcel (→ `Parcel`, giving invoice and product name), expected time of loss, description, created time. The reporter's student number is read through `User`, not copied.

Only the parcel's owner may file a report on it — the same ownership rule as pickup.

Open: whether a report has a lifecycle status (received / investigating / resolved) or is a flat list. The brief shows a flat list.

### chat — 1:1 채팅

Both directions: a client can request a chat with an admin, and an admin can start one from a lost report. Needs a conversation entity plus messages, and a transport decision — polling, SSE, or WebSocket. **None of the three is configured in the current stack**, and the choice affects `SecurityConfig` (a WebSocket handshake authenticates differently from a Bearer-token REST call).

### notification — 알림

Triggered on: registration, arrival, zone assignment, pickup, and a recurring unclaimed reminder carrying the elapsed day count.

The recurring reminder is the part that needs real state. A notification record must remember what was already sent, or the reminder fires again on every scheduler tick. It also needs a scheduler — `@EnableScheduling` is **not** currently on the application class (only `@EnableAsync` is).

The event mechanism already exists in miniature: `ParcelArrivedEvent` is published by `ParcelService.completeParcelScan`, and `ParcelEventListener` handles it with `@Async @TransactionalEventListener(AFTER_COMMIT)` — correct semantics, since a failed notification must not roll back the arrival. It currently only calls `println`. That listener is the right seam to build real notifications onto.

### driver — 택배 기사 + QR

The brief lists drivers as Admin-app users, but they never log in with Google — they are identified by a generated QR code. So a driver is most likely **not** a `User` with a new role, but its own entity holding a name and a QR token, with parcels linked to the driver that delivered them.

This matters for security: the QR-recognition page shows a driver's full parcel list including orderer names. Whoever opens that page must be authenticated as an admin — the QR identifies the *driver*, it must not authenticate the *viewer*.

Open product question #5 in PRODUCT.md.

## Rules encoded in queries, not in the model

Two business rules live in `ParcelRepository` rather than in an entity, which makes them easy to miss:

**3-day pickup retention.** `findClaimedParcelsWithinThreeDays` and `findAllByOwnerAndStatusAndClaimedAtGreaterThanEqualOrderByCreatedAtDesc` filter `claimedAt >= now - 3 days`. Claimed parcels are **filtered, never deleted** — the row remains for audit. The 3-day window is computed in `ParcelService` (`LocalDateTime.now().minusDays(3)`) and passed in, so it appears in two service methods and is not a named constant. Changing the retention period means editing both.

**Neglect measurement.** `Parcel.unclaimedDays(now)` counts whole 24-hour periods (`Parcel.HOURS_PER_UNCLAIMED_DAY`) since `arrivedAt`, not calendar dates (#135, open product question #2). A parcel arriving at 23:50 is at `0` the next morning and crosses to `1` at 23:50 the next day. Until #135 it was a calendar-date difference, so the reminder fired up to a day earlier than `isOverdue`.

`unclaimedDays(now)` also returns `0` for any parcel not in `ARRIVED` status — including `CLAIMED` ones. So it means "days neglected so far", not "days it took to collect". Do not reuse it for the latter.

**Overdue (방치) uses the same count.** `Parcel.isOverdue(now)` is `unclaimedDays(now) >= Parcel.OVERDUE_DAYS`, and the `GET /parcel/unclaimed/ranking` query filters `arrivedAt <= Parcel.overdueArrivedAtThreshold(now)`, which is the same boundary expressed for the database. `UnclaimedReminderScheduler` also uses `unclaimedDays(now)`. Responses carry `elapsedSeconds` / `isOverdue` / `unclaimedDays` so that clients never compare `arrivedAt` (no offset) with the device clock.

**Reminder timing.** The reminder runs every hour from 08:00 to 20:00 by default (`0 0 8-20 * * *`) and sends the highest configured step (1, 3, 5) that `unclaimedDays(now)` has reached and that the `(parcel, type, unclaimedDays)` unique key has not recorded yet. With a run interval of 24 hours or less the count never grows by more than 1 between runs, so every step is sent exactly once — but up to one interval after the parcel actually reached it: within an hour during the day, and at 08:00 the next morning for a step reached after 20:00 (23:50 arrival → day-1 reminder at 08:00 two days later). The earlier once-a-day 08:00 run delayed most reminders by almost a day, since most parcels arrive after 08:00.

## How the TOP 3 ranking works

The unclaimed TOP 3 appears in both apps and is served by `GET /parcel/unclaimed/ranking`. `findTop3ByStatusAndArrivedAtLessThanEqualOrderByArrivedAtAscIdAsc` takes `ARRIVED` parcels that arrived at least `Parcel.OVERDUE_HOURS` ago, oldest first, so filtering, sorting, and limiting all happen in the database. Each rank carries the owner name, zone, `arrivedAt`, and `elapsedSeconds`.

The response includes `owner.name`, so the query loads `owner` through `@EntityGraph`; without it, each row issues an extra select.
