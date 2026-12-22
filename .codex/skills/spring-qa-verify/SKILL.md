---
name: spring-qa-verify
description: "Cross-boundary integration verification for the TaekBaeWatShong server — compare controller signatures against service signatures, DTO factories against entity nullability, thrown exceptions against the declared contract, @PreAuthorize against SecurityConfig, derived query names against entity properties, and principal types against the filter that sets them. Use this skill after implementing or changing any endpoint, before opening a PR, when reviewing a diff on this server, when an endpoint returns 500/null/403 unexpectedly, or whenever asked to verify, audit, QA, or sanity-check backend changes. Verifies connections between layers, not the existence of files — a green ./gradlew build proves almost nothing on this project."
---

# Integration Coherence Verification

Verification for a layered Spring server. The defects that actually reach production here are not inside a class — they are at the seams between two classes that are each individually correct.

## Why the build is not the check

Most tests under `src/test` are Mockito unit tests that stub the layer below — they pass even when the seam between two layers is broken. The tests that boot the whole application (`contextLoads()` and every `@SpringBootTest` whose `classes =` is absent or names `TaekBaeWatShongServerApplication`, such as `ChatbotHttpIntegrationTest` and `ParcelTrackingIntegrationTest`) require a reachable MySQL plus every environment variable `application.yml` reads without a default (currently 12 — the `env` block of `.github/workflows/ci-cd.yml` is the list; `APPLE_PRIVATE_KEY` must be a valid P-256 key, so reuse the CI one). Slice tests such as `WebSocketConfigTest` and `TaskExecutionConfigTest` (`@SpringBootTest(classes = [<Test>.TestApplication::class])` with their own `properties` and `@MockBean`s) need neither and run locally — run them whenever `WebSocketConfig`, `TaskExecutionConfig`, or `StompAuthChannelInterceptor` changes. Two consequences for the whole-application tests:

- If those are unavailable, the whole-application tests fail for reasons unrelated to the change — **report only those as "could not verify", never as a code failure and never as a pass.** `./gradlew test` runs them together with everything else, so check which tests failed in `build/reports/tests/`, or run the unit tests alone with `./gradlew test --tests '<Class>'`. A failing Mockito unit test or slice test is a real failure, never "could not verify".
- Run them only against a disposable local MySQL (e.g. `docker run -e MYSQL_ROOT_PASSWORD=test -e MYSQL_DATABASE=taekbaewatshong -p 3306:3306 mysql:8.0`, matching CI). **Never point `DB_URL` at the development or production database:** the integration tests write and delete rows, `InvoiceNumberBackfillIntegrationTest` rewrites every parcel's invoice number, and `ddl-auto: update` alters the schema as soon as the context boots.
- If they are available and pass, only the paths those tests exercise were proven. Check whether the changed endpoint, role, or query is actually among them before counting it as verified.

Kotlin's compiler catches more than a dynamically typed stack would — a controller calling a service method with the wrong argument types will not compile. What it cannot catch is everything below.

## Run these first

```bash
./gradlew compileKotlin                              # type errors across layers
./gradlew test                                       # context load — repository proxies, bean wiring
git diff --stat main...HEAD                          # scope of the change
```

`compileKotlin` is fast and worth running before any manual analysis. `test` is what validates **derived repository query names**, because Spring Data builds repository proxies at context startup — a typo like `findAllByOnwer` compiles fine and fails only there.

## The seven cross-checks

Each one requires reading **both sides at once**. Reading one side and reasoning about what the other probably does is how these bugs survive review.

### 1. Controller ↔ Service signature and return type

| Left (caller) | Right (callee) |
|---|---|
| `<Agg>Controller` method body | `<Agg>Service` method |

Check: the controller passes what the service expects; the service's return type is the DTO the controller declares in `ResponseEntity<T>`; the controller does no business logic and touches no repository or entity.

Kotlin catches type mismatches. What it does not catch: a controller declaring `ResponseEntity<ParcelResponse>` while the contract promised `ParcelListResponse`, or a controller that quietly grew an `if` branch.

### 2. Response DTO ↔ entity nullability

| Left | Right |
|---|---|
| `<Action>Response` property types | the entity's reachable states |

For each property, ask whether **any reachable state** leaves the source field unset. `ParcelResponse.arrivedAt` is `LocalDateTime?` because a `PENDING` parcel has none. A non-null DTO field fed from a nullable entity field does not compile — but a non-null field fed from a *computed* property that returns a default (like `unclaimedDays` returning `0` for non-arrived parcels) compiles and quietly ships a misleading value.

Also verify the `from()` factory maps **every** constructor parameter, and that no field was added to the DTO without being added to `from()`.

### 3. Thrown exceptions ↔ contract failure table

| Left | Right |
|---|---|
| every `throw` on the code path | the contract's failure table |

`GlobalExceptionHandler` (`@RestControllerAdvice`) maps each sealed exception parent to its `status` property with a `{ "message" }` body. **The thrown type decides the status only if the handler knows that type.** Verify for each throw:

- The exception's sealed parent has an `@ExceptionHandler` in `GlobalExceptionHandler`; a newly added sealed class that is not registered there is a 500. A bare `RuntimeException`, `IllegalArgumentException`, or `IllegalStateException` from a service is a 500 — flag it.
- The subclass passes the status the contract promises as its `status` argument, and its default message matches the documented example. This cannot fail a unit test that only checks the exception type.
- The thrown type belongs to the aggregate whose endpoint throws it (a report endpoint throws `ReportException`, not `ParcelException`).
- `ResponseStatusException` bypasses the handler and returns Spring's default error body without the reason text — if the contract documents a `{ "message" }` body for that path, it is wrong.
- Bean-validation failures (`@Valid`) become 400 `{ "message" }` and run **before** `@PreAuthorize`; a check moved from the DTO into the service runs **after** it, so an unauthorized caller gets 403 instead of 400. Confirm the docs state whichever order the code has.
- Every `@ApiResponses` entry on the controller matches a row in the contract and a real throw (status, body schema `ErrorResponse` vs `DefaultErrorResponse`, example text). Docs drift is invisible to the build.
- Every failure row in the contract has a matching throw, and every throw has a matching row. A throw with no row is undocumented behavior; a row with no throw is a promise the code does not keep.

Watch for exceptions escaping from a layer that has no mapping: `trackingService` turns its failures into `TrackingResult.Unavailable`, but an uncaught `RestClient` exception elsewhere becomes a 500.

### 4. `@PreAuthorize` ↔ `SecurityConfig` ↔ roles

| Left | Right |
|---|---|
| controller mapping paths and `@PreAuthorize` | `SecurityConfig` permitAll list, `Role` enum |

- No `ROLE_` prefix inside `hasRole` / `hasAnyRole` — `ROLE_ROLE_ADMIN` matches nobody and fails closed, so it will not be noticed for weeks.
- Every role name is a real `Role` constant (`STUDENT`, `TEACHER`, `ADMIN`). A typo like `hasRole('TEACHOR')` compiles — it is a string.
- There is **no role hierarchy**: `ADMIN` does not satisfy `hasRole('TEACHER')`. Every permitted role must be listed.
- Any endpoint intended to be public appears verbatim in the permitAll list. Any endpoint *not* intended to be public is not accidentally covered by the `/login/**` or `/oauth2/**` wildcards.
- Endpoints handling one user's data have an ownership check in the service, or a repository query scoped by owner.

### 5. `@AuthenticationPrincipal` type ↔ the filter that authenticates the path

| Left | Right |
|---|---|
| `@AuthenticationPrincipal x: T` in the controller | `JwtAuthenticationFilter` / `CustomOAuth2UserService` |

**This is the highest-value check in this codebase.** `JwtAuthenticationFilter` sets the raw `User` entity as principal; OAuth2 handlers set `UserPrincipal`. Spring injects **`null`** on a type mismatch rather than failing, so the wrong declaration becomes a `NullPointerException` inside the service — a 500 with a confusing stack trace, not a 401.

Every controller currently declares `@AuthenticationPrincipal user: User` — the old `ParcelController` / `UserController` mismatch is resolved (defect 2 in `docs/IMPLEMENTATION-STATUS.md`), and `UserPrincipal` remains only on the OAuth2 login path. So this check now guards new code: flag any controller method reached with a Bearer token that declares `UserPrincipal`, or anything else that is not `User`.

### 6. Repository query names ↔ entity properties

| Left | Right |
|---|---|
| derived method names in `<Agg>Repository` | property names in the entity |

Decompose each derived name into its property path — `findAllByOwnerAndStatusOrderByCreatedAtDesc` → `owner`, `status`, `createdAt` — and confirm each exists on the entity with a compatible type. These fail at **context startup**, not compile time, so `compileKotlin` says nothing about them.

Also verify:

- Every collection-returning query has an explicit `OrderBy` / `ORDER BY`; without one MySQL row order is unspecified and the endpoint returns different orderings between calls.
- `@Query` JPQL references entity and property names (`Parcel p ... p.claimedAt`), not table or column names.
- `@Param` names match the JPQL placeholders exactly.

### 7. Lazy associations ↔ DTO field access (N+1)

| Left | Right |
|---|---|
| the repository method feeding a list endpoint | the `from()` factory's field reads |

If the DTO factory dereferences a `FetchType.LAZY` association — `parcel.owner.name` in `ParcelResponse.from` — and the query returns a collection, that is one extra SELECT per row. Confirm the query uses `JOIN FETCH`, or flag it.

With `show-sql: true` already set in `application.yml`, this is directly observable if the app can be run: call the endpoint and count `select` lines. If it cannot be run, the static read of both sides is sufficient to flag it.

## Report format

Write to `_workspace/04_qa_report.md`:

```markdown
# QA Report — <feature>

## Verified
| # | Check | Result | Evidence |
|---|-------|--------|----------|
| 1 | Controller ↔ Service | PASS | ParcelController.kt:71 → ParcelService.kt:124, both ParcelClaimResponse |

## Findings
### [BLOCKER] <one-line defect>
- **Where:** `path/File.kt:LINE` ↔ `path/Other.kt:LINE`
- **Failure:** concrete input → wrong output/crash
- **Fix:** specific change, addressed to the owning agent

## Not verified
- <check> — <why: no DB, cannot boot context, etc.>
```

Severity: **BLOCKER** (wrong behavior at runtime — mismatched principal, unmapped exception, broken role gate, missing permitAll), **MAJOR** (correct but wrong under load or edge cases — N+1, missing OrderBy, unhandled null), **MINOR** (style, naming, dead code).

**The "Not verified" section is mandatory and must not be empty when the environment blocked something.** Silence about an unrun check reads as a pass. On this project, at minimum, anything requiring a live database goes there unless the context genuinely booted.

## Reporting discipline

- Cite `file:line` on **both** sides of a boundary finding. A finding citing one side has not actually been cross-checked.
- Give a concrete failure scenario — "a STUDENT calling the new endpoint gets 500 instead of 200 because it declares `UserPrincipal`, which is null under the JWT filter" — not "principal type may be wrong".
- Send boundary findings to **both** owning agents, since either side could be the one to change.
- Never report a passing check you did not run. If `./gradlew test` could not run, the build row is "not verified", not "PASS".

## Incremental use

Run these checks **as each piece lands**, not once at the end. Check 1 and 3 as soon as a service and controller pair exists; checks 4 and 5 the moment an endpoint is annotated; checks 6 and 7 when the repository method is written. A principal-type mismatch found at the first endpoint costs one line; found after five endpoints copied the same pattern, it costs five and a behavior discussion.

## Language rule

**Skill and agent definition files are written in English. Everything produced for a human is written in Korean** — every response to the user, workspace notes and reports meant for the team, commit messages (after the English type prefix), PR bodies, review comments, and thread replies. Code identifiers, package names, and log output stay English; user-facing exception messages stay Korean.
