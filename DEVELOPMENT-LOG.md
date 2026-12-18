# Development Log — Amoré Salon Booking System

Concise record of implemented changes. Newest entries are added at the bottom.
Each entry records what changed, which files were touched and how it was verified.

## Phase 2.1 — Booking lock

- Date: 2026-12-18
- Status: implemented and verified; commit pending approval
- Files changed:
  - `backend/src/main/java/com/salon/repository/StylistRepository.java`
  - `backend/src/main/java/com/salon/service/BookingService.java`
  - `REMEDIATION-TRACKER.md`
  - `DEVELOPMENT-LOG.md` (new file)
- What changed:
  - Added `StylistRepository.findByIdForUpdate(Long id)` with
    `@Lock(LockModeType.PESSIMISTIC_WRITE)`. It locks one stylist row by
    primary key, and the lock is held until the transaction commits.
  - Called it in `BookingService.createBooking` and
    `BookingService.rescheduleBooking`, inside the existing `@Transactional`
    methods, after input validation and before the availability check.
  - Kept the existing `lockConfirmedBookingsForDate` lock and the
    `UQ_bookings_slot` unique index as backstops.
  - Updated code comments to describe the new lock order.
- Verification:
  - `./mvnw -o test-compile` → BUILD SUCCESS
  - Unit subset (7 test classes) → 42 tests, 0 failures, 0 errors
  - Full suite `./mvnw -o test` → 102 tests, 0 failures, 0 errors
- Remaining issues: none known. The overlapping-time race tests are planned for
  Phase 2.2 and are not part of this entry.

## Phase 2.2 — Booking horizon and race coverage

- Date: 2026-12-18
- Status: implemented and verified; commit pending approval
- Files changed:
  - `backend/src/main/java/com/salon/service/BookingService.java`
  - `backend/src/test/java/com/salon/service/BookingServiceRaceTest.java`
  - `backend/src/test/java/com/salon/BookingApiIntegrationTest.java`
  - `backend/src/test/java/com/salon/LegacyBookingGateTest.java`
  - `backend/src/test/java/com/salon/BookingOverlapRaceTest.java` (new file)
  - `REMEDIATION-TRACKER.md`
  - `DEVELOPMENT-LOG.md`
  - `README.md` (test count only)
- What changed:
  - Added the server-side booking horizon in `BookingService` (`BOOKING_HORIZON_DAYS = 16`,
    `requireWithinHorizon`). It applies to `createBooking` and `rescheduleBooking`.
    Today + 16 is accepted; today + 17 returns 400.
  - Kept the Phase 2.1 stylist row lock unchanged.
  - Moved the API integration test dates into the horizon (next Monday) in
    `BookingApiIntegrationTest` and `LegacyBookingGateTest`, and moved
    `BookingServiceRaceTest.FUTURE_DATE` to today + 10 days.
  - Added horizon boundary and overlapping distinct-start lost-race unit tests.
  - Added `BookingOverlapRaceTest`: two concurrent HTTP booking requests
    (12:00 and 12:15) with ready/start latches. It asserts one 201, one 409
    and one CONFIRMED row, and cleans up only its own fixture rows.
  - Updated the README test count from 102 to 108.
- Verification:
  - `./mvnw -o test-compile` → BUILD SUCCESS
  - `BookingServiceRaceTest` → 8 tests, 0 failures, 0 errors
  - `BookingOverlapRaceTest` → 1 test, 0 failures, 0 errors
  - Full suite `./mvnw -o test` → 108 tests, 0 failures, 0 errors
- Remaining issues: the full suite ran against the configured database URL
  (`spring.datasource.url`), not against a separately verified `SalonBooking_Test`
  URL. The integration tests now use next Monday, which may not be empty on a
  shared dev database with real bookings.
- Commit: `fix(booking): enforce booking horizon and cover overlapping starts`
