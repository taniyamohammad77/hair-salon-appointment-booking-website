package com.salon;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.salon.entity.BookingEntity;
import com.salon.entity.BookingStatus;
import com.salon.entity.UserEntity;
import com.salon.repository.BookingRepository;
import com.salon.repository.UserRepository;
import com.salon.service.VerificationService;

import jakarta.persistence.EntityManager;
import tools.jackson.databind.ObjectMapper;

/**
 * PHASE 2.2: real database concurrency test for overlapping bookings with
 * DIFFERENT start times.
 *
 * Two requests are sent at the same time for the same stylist and date:
 * 12:00 (ends 12:55) and 12:15 (ends 13:10). They overlap but are not the
 * same slot. The stylist row lock (Phase 2.1) must serialize them, so exactly
 * one booking succeeds (201), the other gets 409, and only one CONFIRMED row
 * exists in the database.
 *
 * Fixtures (from data.sql): stylist 1 = Maya (Mon-Fri 09:00-17:00) offers
 * service 1 = Classic Haircut (45 min + 10 buffer = 55 min per booking).
 * Self-cleaning: only rows for RACE_EMAIL are removed before and after.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional(propagation = Propagation.NOT_SUPPORTED) // real commits, like production
class BookingOverlapRaceTest {

	/** Next Monday: within the 16-day booking horizon; Maya works Mondays. */
	private static final LocalDate BOOKING_DATE = LocalDate.now()
			.with(java.time.temporal.TemporalAdjusters.next(DayOfWeek.MONDAY));

	private static final String RACE_EMAIL = "overlaprace@example.com";
	private static final String RACE_PASSWORD = "OverlapRace1";

	private static final String BODY_TEMPLATE = """
			{
			  "serviceId": 1,
			  "stylistId": 1,
			  "date": "%s",
			  "time": "%s",
			  "customerName": "Overlap Race",
			  "phone": "0700000022",
			  "email": "%s",
			  "notes": "concurrency test"
			}
			""";

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private ObjectMapper objectMapper;

	@Autowired
	private BookingRepository bookingRepository;

	@Autowired
	private UserRepository userRepository;

	@Autowired
	private EntityManager entityManager;

	@Test
	void twoConcurrentOverlappingRequests_onlyOneSucceeds() throws Exception {
		// Self-heal: remove rows from this fixture only, in case a run aborted.
		cleanupThisFixture();

		// Create the test account through the API and log in for a bearer token.
		mockMvc.perform(post("/api/auth/signup").contentType(MediaType.APPLICATION_JSON)
				.content("""
						{
						  "name": "Overlap Race",
						  "email": "%s",
						  "password": "%s"
						}
						""".formatted(RACE_EMAIL, RACE_PASSWORD)))
				.andExpect(status().isCreated());
		// PHASE 3.1 / 3.2: creating a booking requires a verified email. The DB
		// stores only a token hash, so hash a known raw test token onto the
		// account and consume it through POST /api/auth/verify before racing.
		entityManager.clear();
		UserEntity account = userRepository.findByEmailIgnoreCase(RACE_EMAIL).orElseThrow();
		String rawToken = VerificationService.hashToken(RACE_EMAIL);
		account.setVerificationToken(VerificationService.hashToken(rawToken));
		account.setTokenExpiryDate(LocalDateTime.now().plusHours(1));
		userRepository.saveAndFlush(account);
		mockMvc.perform(post("/api/auth/verify").contentType(MediaType.APPLICATION_JSON)
				.content("{\"token\": \"" + rawToken + "\"}"))
				.andExpect(status().isOk());
		MvcResult login = mockMvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
				.content("""
						{
						  "email": "%s",
						  "password": "%s"
						}
						""".formatted(RACE_EMAIL, RACE_PASSWORD)))
				.andExpect(status().isOk()).andReturn();
		String token = "Bearer "
				+ objectMapper.readTree(login.getResponse().getContentAsString()).path("token").asString();

		String bodyA = BODY_TEMPLATE.formatted(BOOKING_DATE, "12:00", RACE_EMAIL);
		String bodyB = BODY_TEMPLATE.formatted(BOOKING_DATE, "12:15", RACE_EMAIL);

		// Both threads signal ready, then wait on one start gate so the two
		// requests race each other instead of running one after the other.
		CountDownLatch ready = new CountDownLatch(2);
		CountDownLatch start = new CountDownLatch(1);
		ExecutorService pool = Executors.newFixedThreadPool(2);
		try {
			Future<Integer> first = pool.submit(() -> raceRequest(token, bodyA, ready, start));
			Future<Integer> second = pool.submit(() -> raceRequest(token, bodyB, ready, start));

			assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
			start.countDown();

			List<Integer> statuses = List.of(first.get(30, TimeUnit.SECONDS), second.get(30, TimeUnit.SECONDS));

			// Exactly one 201 and one 409 — never two 201s and never a 500.
			assertThat(statuses).containsExactlyInAnyOrder(201, 409);
		} finally {
			pool.shutdownNow();
			pool.awaitTermination(5, TimeUnit.SECONDS);
		}

		// Exactly one CONFIRMED booking remains for this fixture account.
		entityManager.clear();
		var rows = bookingRepository.findByEmailIgnoreCaseOrderByBookingDateDescBookingTimeDesc(RACE_EMAIL);
		assertThat(rows).hasSize(1);
		assertThat(rows.get(0).getStatus()).isEqualTo(BookingStatus.CONFIRMED);
		assertThat(rows.get(0).getBookingDate()).isEqualTo(BOOKING_DATE);
		assertThat(rows.get(0).getBookingTime()).isIn(java.time.LocalTime.of(12, 0), java.time.LocalTime.of(12, 15));
	}

	/** Waits for the start gate, then sends one booking request and returns its status. */
	private int raceRequest(String bearer, String body, CountDownLatch ready, CountDownLatch start) throws Exception {
		ready.countDown();
		if (!start.await(5, TimeUnit.SECONDS)) {
			return -1;
		}
		MvcResult result = mockMvc.perform(post("/api/bookings")
				.header("Authorization", bearer)
				.contentType(MediaType.APPLICATION_JSON)
				.content(body)).andReturn();
		return result.getResponse().getStatus();
	}

	/** Removes only rows that belong to this fixture (RACE_EMAIL). */
	private void cleanupThisFixture() {
		entityManager.clear();
		var rows = bookingRepository.findByEmailIgnoreCaseOrderByBookingDateDescBookingTimeDesc(RACE_EMAIL);
		if (!rows.isEmpty()) {
			bookingRepository.deleteAll(rows);
			bookingRepository.flush();
		}
		var account = userRepository.findByEmailIgnoreCase(RACE_EMAIL).orElse(null);
		if (account != null) {
			userRepository.delete(account);
			userRepository.flush();
		}
	}

	@AfterAll
	static void cleanup(@Autowired BookingRepository bookingRepository,
			@Autowired UserRepository userRepository,
			@Autowired EntityManager entityManager) {
		entityManager.clear();
		var rows = bookingRepository.findByEmailIgnoreCaseOrderByBookingDateDescBookingTimeDesc(RACE_EMAIL);
		bookingRepository.deleteAll(rows);
		bookingRepository.flush();
		var account = userRepository.findByEmailIgnoreCase(RACE_EMAIL).orElse(null);
		if (account != null) {
			userRepository.delete(account);
		}
		userRepository.flush();
		System.out.println("[BookingOverlapRaceTest] cleaned up test bookings + account for " + RACE_EMAIL);
	}
}
