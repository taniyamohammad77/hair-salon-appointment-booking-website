package com.salon;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.temporal.TemporalAdjusters;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import com.salon.entity.BookingEntity;
import com.salon.entity.BookingStatus;
import com.salon.entity.UserEntity;
import com.salon.repository.BookingRepository;
import com.salon.repository.ReviewRepository;
import com.salon.repository.UserRepository;
import com.salon.service.VerificationService;

import jakarta.persistence.EntityManager;
import tools.jackson.databind.ObjectMapper;

/**
 * PHASE 3.1 — verified-email gate integration tests: MockMvc → controller →
 * services → JPA → the real local SQL Server (isolated `SalonBooking_Test`
 * when the documented override is passed).
 *
 * One account is created through the signup API and stays unverified for the
 * first two orders:
 *   - POST /api/bookings → 403 with the booking verification message and no
 *     booking row is created.
 *   - POST /api/reviews → 403 with the review verification message BEFORE the
 *     booking lookup (an unknown booking id returns the verification 403, not
 *     404) and no review row is created.
 * The account is then verified through the real POST /api/auth/verify API.
 * The same bearer token can now create a booking (201) and review an own
 * past booking (201).
 *
 * Self-cleaning: bookings (+ reviews via the FK CASCADE) and the account are
 * removed in @AfterAll; setup clears residue from an aborted earlier run.
 */
@SpringBootTest
@AutoConfigureMockMvc
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
@org.springframework.transaction.annotation.Transactional(
		propagation = org.springframework.transaction.annotation.Propagation.NOT_SUPPORTED)
class VerificationGateApiIntegrationTest {

	private static final String TEST_EMAIL = "verificationgate@example.com";
	private static final String TEST_PASSWORD = "VerifyGate1";
	private static final String TEST_NAME = "Verify Gate";

	private static final String BOOKING_MSG =
			"Please verify your email address before booking. Check your inbox for the verification link.";
	private static final String REVIEW_MSG =
			"Please verify your email address before leaving a review. Check your inbox for the verification link.";

	/** Next Monday: inside the 16-day horizon; Maya works Mondays. */
	private static final LocalDate FUTURE_DATE = LocalDate.now()
			.with(TemporalAdjusters.next(DayOfWeek.MONDAY));

	private static boolean initialized;
	private static String bearer;
	private static Long pastBookingId;

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private ObjectMapper objectMapper;

	@Autowired
	private BookingRepository bookingRepository;

	@Autowired
	private ReviewRepository reviewRepository;

	@Autowired
	private UserRepository userRepository;

	@Autowired
	private EntityManager entityManager;

	// ---------- fixture ----------

	private synchronized void setup() throws Exception {
		if (initialized) {
			return;
		}
		entityManager.clear();
		selfHeal();

		mockMvc.perform(post("/api/auth/signup").contentType(MediaType.APPLICATION_JSON)
				.content("""
						{
						  "name": "%s",
						  "email": "%s",
						  "password": "%s"
						}
						""".formatted(TEST_NAME, TEST_EMAIL, TEST_PASSWORD)))
				.andExpect(status().isCreated());

		String loginBody = mockMvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
				.content("""
						{
						  "email": "%s",
						  "password": "%s"
						}
						""".formatted(TEST_EMAIL, TEST_PASSWORD)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.verified").value(false))
				.andReturn().getResponse().getContentAsString();
		bearer = "Bearer " + objectMapper.readTree(loginBody).path("token").asString();

		// Own past-CONFIRMED booking inserted directly (the API cannot create
		// past bookings) so the review flow has a genuinely eligible target.
		BookingEntity b = new BookingEntity();
		b.setServiceId(1L);
		b.setStylistId(1L);
		b.setBookingDate(LocalDate.now().minusDays(2));
		b.setBookingTime(LocalTime.of(10, 0));
		b.setEndTime(LocalTime.of(10, 55));
		b.setStatus(BookingStatus.CONFIRMED);
		b.setCustomerName("Verify Gate");
		b.setPhone("0700000000");
		b.setEmail(TEST_EMAIL);
		b.setCreatedAt(LocalDateTime.now());
		pastBookingId = bookingRepository.saveAndFlush(b).getId();

		initialized = true;
	}

	private void selfHeal() {
		bookingRepository.flush();
		var bookings = bookingRepository
				.findByEmailIgnoreCaseOrderByBookingDateDescBookingTimeDesc(TEST_EMAIL);
		if (!bookings.isEmpty()) {
			bookingRepository.deleteAll(bookings);
			bookingRepository.flush();
		}
		UserEntity account = userRepository.findByEmailIgnoreCase(TEST_EMAIL).orElse(null);
		if (account != null) {
			userRepository.delete(account);
			userRepository.flush();
		}
	}

	private String bookingJson() {
		return """
				{
				  "serviceId": 1,
				  "stylistId": 1,
				  "date": "%s",
				  "time": "13:00",
				  "customerName": "Verify Gate",
				  "phone": "0700000000",
				  "email": "%s",
				  "notes": "verification gate test"
				}
				""".formatted(FUTURE_DATE, TEST_EMAIL);
	}

	private String reviewJson(Long bookingId, int rating, String comment) {
		return "{\"bookingId\": " + bookingId + ", \"rating\": " + rating
				+ (comment == null ? "" : ", \"comment\": \"" + comment + "\"") + "}";
	}

	private int bookingCountForFixture() {
		entityManager.clear();
		return bookingRepository
				.findByEmailIgnoreCaseOrderByBookingDateDescBookingTimeDesc(TEST_EMAIL).size();
	}

	// ---------- unverified: blocked, no DB rows ----------

	@Test
	@Order(1)
	void unverified_createBooking_returns403_andCreatesNoRow() throws Exception {
		setup();
		mockMvc.perform(post("/api/bookings").header("Authorization", bearer)
				.contentType(MediaType.APPLICATION_JSON).content(bookingJson()))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.error").value(BOOKING_MSG));

		// Only the directly inserted past booking exists — the rejected
		// request wrote nothing.
		org.assertj.core.api.Assertions.assertThat(bookingCountForFixture()).isEqualTo(1);
	}

	@Test
	@Order(2)
	void unverified_createReview_returns403_beforeBookingLookup_andCreatesNoReview() throws Exception {
		setup();
		// Unknown booking id: the verification check fires BEFORE the lookup,
		// so this must be the verification 403, not the lookup 404.
		mockMvc.perform(post("/api/reviews").header("Authorization", bearer)
				.contentType(MediaType.APPLICATION_JSON)
				.content(reviewJson(999999L, 5, "Unknown booking.")))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.error").value(REVIEW_MSG));

		// Eligible own booking: still blocked by the verification gate.
		mockMvc.perform(post("/api/reviews").header("Authorization", bearer)
				.contentType(MediaType.APPLICATION_JSON)
				.content(reviewJson(pastBookingId, 5, "Unverified review.")))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.error").value(REVIEW_MSG));

		entityManager.clear();
		org.assertj.core.api.Assertions.assertThat(reviewRepository.existsByBookingId(pastBookingId))
				.isFalse();
	}

	// ---------- verified: allowed ----------

	@Test
	@Order(3)
	void verified_accountCanCreateBooking_returns201() throws Exception {
		setup();
		// PHASE 3.2: the DB stores only a token hash, so hash a known raw test
		// token onto the account and post the raw token to the verify API.
		entityManager.clear();
		UserEntity account = userRepository.findByEmailIgnoreCase(TEST_EMAIL).orElseThrow();
		String rawToken = VerificationService.hashToken(TEST_EMAIL);
		account.setVerificationToken(VerificationService.hashToken(rawToken));
		account.setTokenExpiryDate(LocalDateTime.now().plusHours(1));
		userRepository.saveAndFlush(account);
		mockMvc.perform(post("/api/auth/verify").contentType(MediaType.APPLICATION_JSON)
				.content("{\"token\": \"" + rawToken + "\"}"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.verified").value(true));

		// The SAME bearer token now passes the gate (the service reads the
		// verified flag fresh from the database on every request).
		mockMvc.perform(post("/api/bookings").header("Authorization", bearer)
				.contentType(MediaType.APPLICATION_JSON).content(bookingJson()))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.date").value(FUTURE_DATE.toString()))
				.andExpect(jsonPath("$.time").value("13:00"));

		org.assertj.core.api.Assertions.assertThat(bookingCountForFixture()).isEqualTo(2);
	}

	@Test
	@Order(4)
	void verified_accountCanCreateReview_returns201() throws Exception {
		setup();
		mockMvc.perform(post("/api/reviews").header("Authorization", bearer)
				.contentType(MediaType.APPLICATION_JSON)
				.content(reviewJson(pastBookingId, 5, "Verified review.")))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.bookingId").value(pastBookingId.intValue()))
				.andExpect(jsonPath("$.rating").value(5));

		entityManager.clear();
		org.assertj.core.api.Assertions.assertThat(reviewRepository.existsByBookingId(pastBookingId))
				.isTrue();
	}

	// ---------- cleanup ----------

	@AfterAll
	static void cleanup(@Autowired BookingRepository bookingRepository,
			@Autowired ReviewRepository reviewRepository,
			@Autowired UserRepository userRepository,
			@Autowired EntityManager entityManager) {
		entityManager.clear();
		// reviews go with the bookings via the FK ON DELETE CASCADE
		bookingRepository.deleteAll(bookingRepository
				.findByEmailIgnoreCaseOrderByBookingDateDescBookingTimeDesc(TEST_EMAIL));
		UserEntity account = userRepository.findByEmailIgnoreCase(TEST_EMAIL).orElse(null);
		if (account != null) {
			userRepository.delete(account);
		}
		bookingRepository.flush();
		userRepository.flush();
		reviewRepository.flush();
		initialized = false;
		System.out.println("[VerificationGateApiIntegrationTest] cleaned up bookings + reviews + account for "
				+ TEST_EMAIL);
	}
}
