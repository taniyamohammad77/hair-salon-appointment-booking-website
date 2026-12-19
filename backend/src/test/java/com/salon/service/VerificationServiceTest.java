package com.salon.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mock.env.MockEnvironment;

import com.salon.dto.AuthDtos.VerificationResponse;
import com.salon.entity.UserEntity;
import com.salon.repository.UserRepository;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;

/**
 * PHASE 5 / 3.2 unit tests — verification token generation, SHA-256 hashing,
 * hash-only storage, hash-based lookup and the dev-profile log rule. No Spring
 * context and no DB. The DB-backed flows (issue → verify → consume, expiry,
 * resend rotation) are covered end-to-end by
 * {@code EmailVerificationApiIntegrationTest} against the real database.
 */
class VerificationServiceTest {

	private static final Pattern HEX64 = Pattern.compile("^[0-9a-f]{64}$");

	private Logger serviceLogger;
	private ListAppender<ILoggingEvent> logAppender;

	@BeforeEach
	void attachLogAppender() {
		serviceLogger = (Logger) LoggerFactory.getLogger(VerificationService.class);
		logAppender = new ListAppender<>();
		logAppender.start();
		serviceLogger.addAppender(logAppender);
	}

	@AfterEach
	void detachLogAppender() {
		serviceLogger.detachAppender(logAppender);
		logAppender.stop();
	}

	@SuppressWarnings("unchecked")
	private static VerificationService service(UserRepository userRepository, String mailHost,
			MockEnvironment environment) {
		ObjectProvider<JavaMailSender> mailSender = mock(ObjectProvider.class);
		return new VerificationService(userRepository, mailSender, 1440,
				"http://localhost:8081/verify.html", "no-reply@amore-salon.example", mailHost, environment);
	}

	private static UserEntity account(String email) {
		UserEntity user = new UserEntity();
		user.setName("Unit Test");
		user.setEmail(email);
		return user;
	}

	private String loggedText() {
		StringBuilder sb = new StringBuilder();
		for (ILoggingEvent event : logAppender.list) {
			sb.append(event.getFormattedMessage()).append('\n');
		}
		return sb.toString();
	}

	// ---------- token generation (unchanged CSPRNG) ----------

	@Test
	void newToken_is64LowercaseHexChars_fittingTheDbColumn() {
		// NVARCHAR(64) in schema.sql — a longer token would be truncated.
		String token = VerificationService.newToken();
		assertTrue(HEX64.matcher(token).matches(),
				"token must be exactly 64 lowercase hex chars, got: length=" + token.length());
	}

	@Test
	void newToken_isUniqueAcrossCalls() {
		// 256 bits of CSPRNG output: collisions are not realistically
		// reachable, and uniqueness is what keeps single-use consumption safe.
		Set<String> seen = new HashSet<>();
		for (int i = 0; i < 100; i++) {
			assertTrue(seen.add(VerificationService.newToken()), "duplicate token at iteration " + i);
		}
		assertEquals(100, seen.size());
	}

	@Test
	void newToken_differsFromEveryPriorPattern() {
		assertNotEquals(VerificationService.newToken(), VerificationService.newToken());
	}

	// ---------- SHA-256 hashing ----------

	@Test
	void hashToken_knownInput_matchesSha256Vector() {
		// SHA-256("abc") — standard test vector.
		assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
				VerificationService.hashToken("abc"));
	}

	@Test
	void hashToken_isDeterministic_and64LowercaseHex() {
		String raw = "0123456789abcdef".repeat(4);
		String first = VerificationService.hashToken(raw);
		String second = VerificationService.hashToken(raw);
		assertEquals(first, second, "same raw token must always hash to the same stored value");
		assertTrue(HEX64.matcher(first).matches(), "hash must fit the NVARCHAR(64) column");
		assertNotEquals(raw, first, "stored value must differ from the raw token");
	}

	// ---------- hash-only storage + hash-based lookup ----------

	@Test
	void issueToken_storesHashOnly_andReturnsRawToken() {
		UserRepository userRepository = mock(UserRepository.class);
		VerificationService service = service(userRepository, "", new MockEnvironment());
		UserEntity user = account("issue@example.com");

		String raw = service.issueToken(user);

		assertTrue(HEX64.matcher(raw).matches(), "raw token must be 64 lowercase hex chars");
		assertEquals(VerificationService.hashToken(raw), user.getVerificationToken(),
				"the entity must store only the SHA-256 hash of the raw token");
		assertNotEquals(raw, user.getVerificationToken());
		assertNotNull(user.getTokenExpiryDate());
		assertTrue(user.getTokenExpiryDate().isAfter(LocalDateTime.now()),
				"expiry must be in the future");
	}

	@Test
	void verify_hashesIncomingToken_andLooksUpByHash() {
		UserRepository userRepository = mock(UserRepository.class);
		VerificationService service = service(userRepository, "", new MockEnvironment());
		String raw = "c".repeat(64);
		String hash = VerificationService.hashToken(raw);
		UserEntity user = account("verify@example.com");
		user.setVerificationToken(hash);
		user.setTokenExpiryDate(LocalDateTime.now().plusHours(1));
		when(userRepository.findByVerificationToken(hash)).thenReturn(Optional.of(user));

		VerificationResponse response = service.verify("  " + raw + "  ");

		assertTrue(response.verified());
		verify(userRepository).findByVerificationToken(hash);
		verify(userRepository, never()).findByVerificationToken(raw);
		assertTrue(user.isEmailVerified());
		assertNull(user.getVerificationToken(), "token hash must be consumed on success");
		assertNull(user.getTokenExpiryDate());
	}

	// ---------- dev-profile logging rule ----------

	@Test
	void sendVerificationEmail_devProfileWithoutMailHost_logsFullLink() {
		MockEnvironment environment = new MockEnvironment();
		environment.setActiveProfiles("dev");
		VerificationService service = service(mock(UserRepository.class), "", environment);
		UserEntity user = account("dev@example.com");
		String raw = "d".repeat(64);

		service.sendVerificationEmail(user, raw);

		String log = loggedText();
		assertTrue(log.contains("[DEV MAIL]"), "dev profile must log the DEV MAIL marker");
		assertTrue(log.contains("dev@example.com"));
		assertTrue(log.contains("http://localhost:8081/verify.html?token=" + raw),
				"dev profile must log the full link with the raw token");
	}

	@Test
	void sendVerificationEmail_nonDevProfileWithoutMailHost_logsWarningWithEmailOnly() {
		// No dev profile active — must never log the token or the link.
		MockEnvironment environment = new MockEnvironment();
		VerificationService service = service(mock(UserRepository.class), "", environment);
		UserEntity user = account("prod@example.com");
		String raw = "e".repeat(64);

		service.sendVerificationEmail(user, raw);

		assertEquals(1, logAppender.list.size(), "exactly one log event expected");
		ILoggingEvent event = logAppender.list.get(0);
		assertEquals(Level.WARN, event.getLevel(), "non-dev fallback must log at WARN");
		String message = event.getFormattedMessage();
		assertTrue(message.contains("prod@example.com"), "warning must include the email");
		assertFalse(message.contains(raw), "warning must never include the token");
		assertFalse(message.contains("token="), "warning must never include the link");
		assertFalse(message.contains("http"), "warning must never include the link");
	}

	@Test
	void sendVerificationEmail_nonDevWhenOtherProfileActive_stillLogsWarningOnly() {
		MockEnvironment environment = new MockEnvironment();
		environment.setActiveProfiles("prod");
		VerificationService service = service(mock(UserRepository.class), "", environment);
		UserEntity user = account("other@example.com");
		String raw = "f".repeat(64);

		service.sendVerificationEmail(user, raw);

		assertEquals(1, logAppender.list.size());
		ILoggingEvent event = logAppender.list.get(0);
		assertEquals(Level.WARN, event.getLevel());
		assertFalse(event.getFormattedMessage().contains(raw));
		assertFalse(event.getFormattedMessage().contains("token="));
	}

	@Test
	void sendVerificationEmail_nullRawToken_logsNothing() {
		MockEnvironment environment = new MockEnvironment();
		environment.setActiveProfiles("dev");
		VerificationService service = service(mock(UserRepository.class), "", environment);
		service.sendVerificationEmail(account("none@example.com"), null);
		assertTrue(logAppender.list.isEmpty(), "no token means nothing to log or send");
	}
}
