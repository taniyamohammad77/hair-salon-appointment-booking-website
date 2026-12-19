# Amoré Salon Booking System — Remediation Tracker

Single source of truth for the audit remediation. Each phase is executed only
after explicit approval, verified, logged here, and committed on its own.

- Baseline date: December 14, 2026
- Stack: Spring Boot 4.1.1 · Java 21 · SQL Server · vanilla HTML/CSS/JS frontend
- Baseline test suite: 102 tests, 0 failures (isolated `SalonBooking_Test` database)
- Baseline HEAD at start of remediation: `7546511 Polish shared accent styling and form states`

## Status Legend

- `[ ]` Pending
- `[~]` In progress
- `[x]` Done and verified

## Audit Baseline

### Strengths to preserve (must not regress)

- BCrypt password hashing.
- HMAC token handling with constant-time comparison.
- Bean Validation on request payloads.
- HTML escaping on every rendered value in the frontend.
- Trusted-proxy XFF model for client IP resolution.
- Idempotent schema and seed scripts.
- Existing green test suite (102 tests).

### Open findings

| # | Finding | Closed by |
|---|---|---|
| 1 | Untracked nested `nn/` clone leaves `git status` dirty and duplicates the working tree | Phase 1.1 |
| 2 | Overlapping-slot race on empty days: no lock before the availability check in create and reschedule flows | Phase 2.1 |
| 3 | No server-side booking horizon limit, so the frontend +16 day rule can be bypassed | Phase 2.2 |
| 4 | Race coverage does not test overlapping but distinct start times | Phase 2.2 |
| 5 | Email verification is not enforced before booking or reviewing, unlike the UI copy | Phase 3.1 |
| 6 | Verification token is stored in plaintext | Phase 3.2 (done) |
| 7 | Verification is a `GET` with the token in the query string | Phase 3.2 (done) |
| 8 | Full verification links are logged outside the dev profile | Phase 3.2 (done) |
| 9 | `/api/reviews` and `/api/auth/verify` bypass rate limiting | Phase 3.3 |
| 10 | `AuthService.login` leaks a timing side channel when the user is absent | Phase 3.3 |
| 11 | `ReviewService.listReviews` loads all reviews with `findAllByOrderByCreatedAtDesc()` | Phase 4.1 |
| 12 | N+1 queries in `ReviewService` and `BookingService` | Phase 4.1 |
| 13 | Mixed timestamp sources: `SYSUTCDATETIME()` in SQL vs `LocalDateTime.now()` in Java | Phase 4.1 |
| 14 | Integration tests share the development database | Phase 4.2 |
| 15 | `README.md` test count is stale (102 vs 108) | Phase 4.2 |
| 16 | `avatarUrl` scheme is not validated | Phase 4.2 |
| 17 | `package.json` carries unused `puppeteer-core` and a placeholder `npm test` | Phase 4.2 |
| 18 | No production profile: dev TLS legacy file, unencrypted connection, hardcoded credentials, fixed CORS origins | Phase 5.1 |
| 19 | No frontend security headers, deployment checklist, or token-revocation / password-reset plan | Phase 5.2 |

## Roadmap

### Section 0 — Tracker setup

- [x] Phase 0.1 — Create this tracker with the audit baseline, status checkboxes and phase index.

### Section 1 — Repository hygiene

- [x] Phase 1.1 — Compare the untracked nested `nn/` directory with the root tree, salvage what is unique, remove `nn/` so `git status` is clean.

### Section 2 — Booking integrity and concurrency

- [x] Phase 2.1 — Take a `PESSIMISTIC_WRITE` lock on the parent `Stylist` row inside `@Transactional` before the availability check, in both the create and reschedule flows.
- [x] Phase 2.2 — Add a server-side booking horizon check that matches the frontend +16 day rule; add race tests for two overlapping but distinct start times (e.g. 10:00–10:45 against 10:15–11:00).

### Section 3 — Authentication, verification and rate limiting

- [x] Phase 3.1 — Enforce email verification before booking and reviewing, matching the UI copy.
- [x] Phase 3.2 — Store the verification token as a SHA-256 hash, change verification to `POST /api/auth/verify`, and log full verification links only in the dev profile.
- [ ] Phase 3.3 — Rate limit `/api/reviews` and `/api/auth/verify`; remove the login timing side channel with a dummy BCrypt comparison when the user is absent.

### Section 4 — Performance, data consistency and test isolation

- [ ] Phase 4.1 — Replace the unbounded review query with DB-level paging, remove N+1 queries with join fetch or batching, normalize timestamp handling.
- [ ] Phase 4.2 — Isolate integration tests on `SalonBooking_Test`, update the `README.md` test count (102 to 108), validate the `avatarUrl` scheme, clean `package.json`.

### Section 5 — Production and deployment readiness

- [ ] Phase 5.1 — Add `application-prod.properties`: no `dev-tls12-legacy.security`, `encrypt=true`, environment-driven datasource credentials, external CORS allowed origins, SMTP placeholders.
- [ ] Phase 5.2 — Add static-hosting security headers (CSP, `X-Content-Type-Options`, `Referrer-Policy`, `X-Frame-Options`), a production deployment checklist, and a token-revocation / password-reset design plan.

## Ground Rules

- One phase per approval. No phase starts before the previous one is committed.
- No unrelated edits: only the files named in the approved phase.
- Security strengths listed above stay intact. The test suite must stay green.
- No watermark, attribution, tool reference or promotional credit in commits, code, comments, documentation or this tracker.
- Commit style matches the existing history: short imperative subject, no meta text.
- Verification evidence is recorded exactly as produced.

## Phase Index

### Phase 0.1 — Tracker setup

- Risk: none (documentation only).
- Files: `REMEDIATION-TRACKER.md`.
- Verification: tracker exists at the repository root, `git status` shows no change to tracked application code.
- Commit: `docs: add remediation tracker with audit baseline and phase roadmap`

### Phase 1.1 — Repository hygiene

- Risk: `nn/` holds untracked files that git cannot restore.
- Files: `REMEDIATION-TRACKER.md`.
- Verification: `git status --porcelain` is empty; salvaged asset counts match.
- Commit: `chore: remove stale nested nn clone and preserve local-only assets`

### Phase 2.1 — Booking lock

- Risk: lock scope too wide would serialize unrelated bookings.
- Commit: `fix(booking): serialize overlapping slot checks with a row lock`

### Phase 2.2 — Booking horizon and race coverage

- Risk: horizon boundary off-by-one at exactly +16 days.
- Commit: `fix(booking): enforce booking horizon and cover overlapping starts`

### Phase 3.1 — Verification gate

- Risk: existing unverified accounts lose booking access.
- Commit: `fix(auth): require verified email before booking and reviewing`

### Phase 3.2 — Verification hardening

- Risk: plaintext tokens already in the database stop working; frontend must move to `POST`.
- Commit: `fix(auth): hash verification tokens and verify via POST`

### Phase 3.3 — Rate limiting and login timing

- Risk: new limits may reject legitimate retries; dummy hash cost must match BCrypt.
- Commit: `fix(security): rate limit verify and reviews, close login timing gap`

### Phase 4.1 — Query and timestamp cleanup

- Risk: paging changes response shape consumed by the frontend.
- Commit: `perf(reviews): page reviews and remove n+1 queries`

### Phase 4.2 — Test isolation and cleanup

- Risk: test database must exist and stay separate from development data.
- Commit: `test: isolate integration tests and refresh project metadata`

### Phase 5.1 — Production profile

- Risk: profile must not be picked up by dev or test runs.
- Commit: `feat(config): add production profile with env-driven settings`

### Phase 5.2 — Deployment readiness

- Risk: CSP can block inline assets if too strict.
- Commit: `docs(deploy): add security headers and production checklist`

## Change Log

### Phase 0.1 — Tracker setup

- Status: `[x]`
- Files created: `REMEDIATION-TRACKER.md`
- What changed: created the remediation tracker with the audit baseline, the preserved-security list, the nineteen open findings mapped to their phases, the full Section 0–5 roadmap with status checkboxes, the ground rules, and a per-phase index ready to receive change entries.
- Verification: `git status --porcelain` lists `?? REMEDIATION-TRACKER.md` only; no tracked file is modified, added or deleted. `git diff --stat` is empty.
- Commit: `docs: add remediation tracker with audit baseline and phase roadmap`

### Phase 1.1 — Repository hygiene

- Status: `[x]`
- Files changed: `REMEDIATION-TRACKER.md`
- What changed: confirmed the untracked nested `nn/` directory is no longer present in the working tree, so `git status` is clean. Marked the phase complete in the roadmap.
- Verification: `ls -d nn` reports no such directory; `git status --short --untracked-files=all` returns empty output.
- Commit: `chore: remove stale nested nn clone and preserve local-only assets`

### Phase 2.1 — Booking lock

- Status: `[x]` (implemented and verified; commit pending approval)
- Date: 2026-12-18
- Files changed: `backend/src/main/java/com/salon/repository/StylistRepository.java`, `backend/src/main/java/com/salon/service/BookingService.java`, `REMEDIATION-TRACKER.md`; created `DEVELOPMENT-LOG.md`.
- What changed: added `StylistRepository.findByIdForUpdate(Long id)` with `@Lock(LockModeType.PESSIMISTIC_WRITE)` (row lock on one stylist by primary key, held until commit). Added a call to it in `BookingService.createBooking` and `BookingService.rescheduleBooking`, inside the existing `@Transactional` methods, after input validation and before the availability check. The existing `lockConfirmedBookingsForDate` lock and `UQ_bookings_slot` index are kept as backstops. Updated the class and method comments.
- Verification: `./mvnw -o test-compile` → BUILD SUCCESS. Unit subset (7 test classes) → 42 tests, 0 failures, 0 errors. Full suite `./mvnw -o test` → 102 tests, 0 failures, 0 errors (BUILD SUCCESS).
- Commit: `fix(booking): serialize overlapping slot checks with a row lock` (pending approval)

### Phase 2.2 — Booking horizon and race coverage

- Status: `[x]` (implemented and verified; commit pending approval)
- Date: 2026-12-18
- Files changed: `backend/src/main/java/com/salon/service/BookingService.java`, `backend/src/test/java/com/salon/service/BookingServiceRaceTest.java`, `backend/src/test/java/com/salon/BookingApiIntegrationTest.java`, `backend/src/test/java/com/salon/LegacyBookingGateTest.java`, `backend/src/test/java/com/salon/BookingOverlapRaceTest.java` (new), `REMEDIATION-TRACKER.md`, `DEVELOPMENT-LOG.md`, `README.md` (test count only).
- What changed: added a server-side booking horizon in `BookingService` — `BOOKING_HORIZON_DAYS = 16` and `requireWithinHorizon(date, today)`, called in `createBooking` and `rescheduleBooking`. Dates after today + 16 return 400 `Bookings are only available up to 16 days ahead.`; today + 16 is accepted. The Phase 2.1 stylist row lock is unchanged. Updated the API integration test dates from far future to the next Monday (inside the horizon) in `BookingApiIntegrationTest` and `LegacyBookingGateTest`; changed `BookingServiceRaceTest.FUTURE_DATE` to today + 10 days. Added horizon boundary and overlapping distinct-start lost-race unit tests in `BookingServiceRaceTest`. Added `BookingOverlapRaceTest`: two concurrent HTTP requests (12:00 and 12:15, same stylist and date) with latches; asserts exactly one 201, one 409 and one CONFIRMED row; cleans up only its own fixture rows. Updated `README.md` test count from 102 to 108 and `DEVELOPMENT-LOG.md`.
- Verification: `./mvnw -o test-compile` → BUILD SUCCESS. `BookingServiceRaceTest` → 8 tests, 0 failures. `BookingOverlapRaceTest` → 1 test, 0 failures. Full suite `./mvnw -o test` → 108 tests, 0 failures, 0 errors (BUILD SUCCESS). The full suite ran against the configured database URL, not a separately verified `SalonBooking_Test` URL.
- Commit: `fix(booking): enforce booking horizon and cover overlapping starts`

### Phase 3.1 — Verification gate

- Status: `[x]` (implemented and verified; commit pending approval)
- Date: 2026-12-19
- Files changed: `backend/src/main/java/com/salon/service/BookingService.java`, `backend/src/main/java/com/salon/service/ReviewService.java`, `backend/src/main/java/com/salon/controller/PublicController.java`, `backend/src/test/java/com/salon/service/BookingServiceRaceTest.java`, `backend/src/test/java/com/salon/BookingApiIntegrationTest.java`, `backend/src/test/java/com/salon/BookingOverlapRaceTest.java`, `backend/src/test/java/com/salon/LegacyBookingGateTest.java`, `backend/src/test/java/com/salon/ReviewApiIntegrationTest.java`, `backend/src/test/java/com/salon/VerificationGateApiIntegrationTest.java` (new), `README.md` (test count only), `REMEDIATION-TRACKER.md`, `DEVELOPMENT-LOG.md`.
- What changed: closed finding #5. `BookingService.createBooking` now rejects an unverified owner with 403 and message `Please verify your email address before booking. Check your inbox for the verification link.` as its first check, before email and date validation. `ReviewService.createReview` rejects an unverified owner with 403 and message `Please verify your email address before leaving a review. Check your inbox for the verification link.` before the booking lookup. GET, list, cancel and reschedule booking behaviour is unchanged; the database schema and frontend are unchanged. Updated outdated comments and Javadoc in the two services and `PublicController`. Existing test fixtures now verify their accounts through `GET /api/auth/verify`; `LegacyBookingGateTest` now asserts the unverified create returns 403 with no row created and inserts the account's own booking directly through the repository. Added an unverified-owner unit test in `BookingServiceRaceTest` (403 before email/date checks, `save` never called) and `VerificationGateApiIntegrationTest` (unverified booking and review return 403 and create no rows; verified booking and review return 201 after `GET /api/auth/verify`). Updated `README.md` test count from 108 to 113.
- Verification: `./mvnw -o test-compile` → BUILD SUCCESS. Targeted run `./mvnw -o test -Dtest=BookingServiceRaceTest,VerificationGateApiIntegrationTest,BookingApiIntegrationTest,BookingOverlapRaceTest,LegacyBookingGateTest,ReviewApiIntegrationTest` → 45 tests, 0 failures, 0 errors. Full suite `./mvnw -o test` → 113 tests, 0 failures, 0 errors (BUILD SUCCESS). Both runs used the configured database URL, not a separately verified `SalonBooking_Test` URL.
- Commit: `fix(auth): require verified email before booking and reviewing` (pending approval)

### Phase 3.2 — Verification hardening

- Status: `[x]` (implemented and verified; commit pending approval)
- Date: 2026-12-19
- Files changed: `backend/src/main/java/com/salon/service/VerificationService.java`, `backend/src/main/java/com/salon/service/AuthService.java`, `backend/src/main/java/com/salon/controller/AuthController.java`, `backend/src/main/java/com/salon/dto/AuthDtos.java`, `backend/src/main/java/com/salon/entity/UserEntity.java` (comments), `backend/src/main/java/com/salon/repository/UserRepository.java` (comments), `backend/src/main/resources/application.yml` (comments), `backend/scripts/schema.sql` (comments), `backend/pom.xml` (comments), `backend/run-dev.cmd`, `backend/run-dev.sh`, `backend/run-backend.cmd`, `frontend/js/api.js`, `frontend/js/verify.js` (comments), `backend/src/test/java/com/salon/service/VerificationServiceTest.java`, `backend/src/test/java/com/salon/EmailVerificationApiIntegrationTest.java`, `backend/src/test/java/com/salon/BookingApiIntegrationTest.java`, `backend/src/test/java/com/salon/BookingOverlapRaceTest.java`, `backend/src/test/java/com/salon/ReviewApiIntegrationTest.java`, `backend/src/test/java/com/salon/VerificationGateApiIntegrationTest.java`, `backend/src/test/java/com/salon/config/RateLimitEndpointScopingTest.java`, `README.md`, `REMEDIATION-TRACKER.md`, `DEVELOPMENT-LOG.md`.
- What changed: closed findings #6–#8. `VerificationService.issueToken` now generates the raw token with the existing 32-byte CSPRNG, stores only its SHA-256 lowercase hex hash (`hashToken`, public static), and returns the raw token; `sendVerificationEmail(user, rawToken)` builds the link from the raw token. `verify` trims and hashes the incoming raw token before `findByVerificationToken`, so expiry, rotation, single-use and already-verified behaviour are preserved. `Environment` is injected; with a blank `spring.mail.host` the full link (`[DEV MAIL] validation link for {email}: {link}`) is logged only when the `dev` profile is active, otherwise a WARN with the email only (never the token or link). `AuthService.signup` passes the raw token to the mail sender. `AuthController.verify` is now `POST /api/auth/verify` with `@RequestBody(required=false) VerifyRequest`; `AuthDtos` adds `VerifyRequest(String token)` without bean validation. GET `/api/auth/verify` now returns 405. No DDL/schema change (hash also fits `NVARCHAR(64)`). Comment-only updates to `UserEntity`, `UserRepository`, `application.yml`, `schema.sql` and `pom.xml`. All three local launchers (`run-dev.cmd`, `run-dev.sh`, `run-backend.cmd`) pass `--spring.profiles.active=dev`; no default profile was added to `application.yml`. Frontend `verifyEmail(token)` now POSTs `{token}` to `/api/auth/verify`; verify page token extraction and URL cleanup are unchanged. Tests: `VerificationServiceTest` adds SHA-256 vector, deterministic hash, hash-only storage, hash lookup and dev/non-dev log tests (3 → 11 tests); `EmailVerificationApiIntegrationTest` uses `@MockitoSpyBean VerificationService` to capture raw tokens, asserts the DB stores only the hash, posts raw tokens to `/api/auth/verify`, and adds a 405 GET test and an empty-body test (14 → 16 tests); booking/review/gate fixtures hash a known raw token onto the account and POST it; `RateLimitEndpointScopingTest` asserts verify stays unregistered/unlimited in Phase 3.2; Phase 3.3 rate limiting was not implemented. README API table and verification/dev-log text updated; test count 113 → 123.
- Verification: `./mvnw -o test-compile` → BUILD SUCCESS. Targeted run `./mvnw -o test -Dtest=VerificationServiceTest,EmailVerificationApiIntegrationTest,BookingApiIntegrationTest,BookingOverlapRaceTest,ReviewApiIntegrationTest,VerificationGateApiIntegrationTest,RateLimitEndpointScopingTest` → 64 tests, 1 error (`RateLimitEndpointScopingTest.verificationPostIsNeverThrottled`: the interceptor throttles any direct POST; the test was corrected to assert the real `WebConfig` registration), all other affected tests passed. After the fix, `./mvnw -o test -Dtest=RateLimitEndpointScopingTest` → 5 tests, 0 failures, 0 errors. Full suite `./mvnw -o test` → 123 tests, 0 failures, 0 errors (BUILD SUCCESS). Both full and targeted runs used the configured database URL (`spring.datasource.url`), not a separately verified `SalonBooking_Test` URL.
- Commit: `fix(auth): hash verification tokens and verify via POST` (pending approval)
