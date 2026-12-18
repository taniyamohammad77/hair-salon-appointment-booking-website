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
