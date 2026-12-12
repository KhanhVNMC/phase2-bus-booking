package dev.busbooking.impl.services;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import dev.busbooking.domain.consts.ActiveStatus;
import dev.busbooking.domain.consts.ServiceFailure;
import dev.busbooking.domain.consts.UserRole;
import dev.busbooking.domain.entities.PendingEmailVerification;
import dev.busbooking.domain.entities.User;
import dev.busbooking.domain.services.IAuthService.LoginResult;
import dev.busbooking.domain.services.IAuthService.Principal;
import dev.busbooking.domain.services.ServiceException;
import dev.busbooking.support.FastPasswordHasher;
import dev.busbooking.support.InMemoryPendingVerificationRepository;
import dev.busbooking.support.InMemoryUserRepository;
import dev.busbooking.support.RecordingVerificationMailer;
import dev.busbooking.support.RecordingVerificationMailer.SentMail;
import dev.busbooking.support.StubAccessTokens;
import dev.busbooking.support.StubVerificationCodes;
import dev.busbooking.support.TestSettings;
import dev.busbooking.utils.Snowflake;

class AuthServiceTest {
	private TestSettings settings;
	private InMemoryUserRepository users;
	private InMemoryPendingVerificationRepository pending;
	private StubVerificationCodes codes;
	private RecordingVerificationMailer mailer;
	private FastPasswordHasher hasher;
	private StubAccessTokens tokens;
	private AuthService auth;

	@BeforeAll
	static void configureSnowflake() {
		Snowflake.configureGlobal(new Snowflake(0));
	}

	@BeforeEach
	void setUp() {
		settings = new TestSettings();
		users = new InMemoryUserRepository();
		pending = new InMemoryPendingVerificationRepository();
		codes = new StubVerificationCodes();
		mailer = new RecordingVerificationMailer();
		hasher = new FastPasswordHasher();
		tokens = new StubAccessTokens();
		auth = new AuthService(settings, users, pending, codes, mailer, hasher, tokens);
	}

	@Test
	void registerNormalizesContactCreatesUnverifiedUserAndSendsOtp() {
		User created = auth.register("  Nguyen Van A  ", "  Alice@Example.COM  ", "Password123", "+84 901.234-567");

		assertTrue(created.id() > 0);
		assertEquals("Nguyen Van A", created.fullName());
		assertEquals("alice@example.com", created.email());
		assertEquals("0901234567", created.phone());
		assertEquals("fast$Password123", created.passwordHash());
		assertEquals(UserRole.USER, created.role());
		assertEquals(ActiveStatus.ACTIVE, created.status());
		assertFalse(created.emailVerified());
		assertEquals(1, users.size());

		PendingEmailVerification savedPending = pending.get("alice@example.com").orElseThrow();
		assertEquals(created.id(), savedPending.userId());
		assertEquals(codes.digest("alice@example.com", "123456"), savedPending.codeDigest());
		assertEquals(1, mailer.count());
		assertEquals(new SentMail("alice@example.com", "123456", 10), mailer.last());
		assertEquals(0, tokens.issueCalls());
	}

	@Test
	void registerSucceedsAndKeepsUserAndOtpWhenMailerThrows() {
		mailer.failWith(new RuntimeException("smtp unavailable"));

		User created = auth.register("Alice", "alice@example.com", "Password123", "0901234567");

		assertEquals(1, users.size());
		assertEquals(created, users.get(created.id()).orElseThrow());
		assertTrue(pending.hasPending("alice@example.com"));
		assertEquals(0, mailer.count());
	}

	@Test
	void registerRejectsDuplicateEmailWithoutSendingMail() {
		users.seed(user(10L, "alice@example.com", UserRole.USER, ActiveStatus.ACTIVE, true));

		ServiceException ex = assertThrows(
			ServiceException.class,
			() -> auth.register("Another", "  ALICE@EXAMPLE.COM  ", "Password123", "0901234567")
		);

		assertEquals(ServiceFailure.EMAIL_ALREADY_EXISTS, ex.failure);
		assertEquals(1, users.size());
		assertEquals(0, users.createCount());
		assertEquals(0, pending.putCount());
		assertEquals(0, mailer.count());
	}

	@Test
	void registerRejectsInvalidInputsWithoutSideEffects() {
		String[][] invalidCases = {
			{ " ", "alice@example.com", "Password123", "0901234567" },
			{ "a".repeat(101), "alice@example.com", "Password123", "0901234567" },
			{ "Alice\nName", "alice@example.com", "Password123", "0901234567" },
			{ "Alice", "bad-email", "Password123", "0901234567" },
			{ "Alice", " ", "Password123", "0901234567" },
			{ "Alice", "alice@example.com", null, "0901234567" },
			{ "Alice", "alice@example.com", "   ", "0901234567" },
			{ "Alice", "alice@example.com", "1234567", "0901234567" },
			{ "Alice", "alice@example.com", "a".repeat(129), "0901234567" },
			{ "Alice", "alice@example.com", "Password123", "+14155552671" },
			{ "Alice", "alice@example.com", "Password123", "09123" },
			{ "Alice", "alice@example.com", "Password123", null }
		};

		for (String[] input : invalidCases) {
			ServiceException ex = assertThrows(
				ServiceException.class,
				() -> auth.register(input[0], input[1], input[2], input[3])
			);
			assertEquals(ServiceFailure.VALIDATION_ERROR, ex.failure);
		}

		assertEquals(0, users.size());
		assertEquals(0, users.createCount());
		assertEquals(0, pending.putCount());
		assertEquals(0, mailer.count());
		assertEquals(0, tokens.issueCalls());
	}

	@Test
	void verifyEmailMarksUserVerifiedAndDeletesPendingOtp() {
		User created = auth.register("Alice", "alice@example.com", "Password123", "0901234567");

		auth.verifyEmail("  ALICE@EXAMPLE.COM  ", " 123456 ");

		assertTrue(users.get(created.id()).orElseThrow().emailVerified());
		assertFalse(pending.hasPending("alice@example.com"));
	}

	@Test
	void verifyEmailRejectsMalformedCodesWithoutChangingUserOrPending() {
		User created = auth.register("Alice", "alice@example.com", "Password123", "0901234567");

		for (String badCode : new String[] { null, "", "   ", "12345", "1234567", "12ab56" }) {
			ServiceException ex = assertThrows(
				ServiceException.class,
				() -> auth.verifyEmail("alice@example.com", badCode)
			);
			assertEquals(ServiceFailure.INVALID_VERIFICATION_CODE, ex.failure);
		}

		assertFalse(users.get(created.id()).orElseThrow().emailVerified());
		assertTrue(pending.hasPending("alice@example.com"));
		assertEquals(0L, pending.attemptCount("alice@example.com"));
	}

	@Test
	void verifyEmailRejectsWhenNoPendingVerificationExists() {
		ServiceException ex = assertThrows(
			ServiceException.class,
			() -> auth.verifyEmail("missing@example.com", "123456")
		);

		assertEquals(ServiceFailure.INVALID_VERIFICATION_CODE, ex.failure);
		assertEquals(0, pending.deleteCount());
	}

	@Test
	void verifyEmailRejectsWrongCodeAndKeepsPendingBelowMaxAttempts() {
		User created = auth.register("Alice", "alice@example.com", "Password123", "0901234567");

		for (int attempt = 1; attempt <= settings.verificationMaxAttempts; attempt++) {
			ServiceException ex = assertThrows(
				ServiceException.class,
				() -> auth.verifyEmail("alice@example.com", "000000")
			);
			assertEquals(ServiceFailure.INVALID_VERIFICATION_CODE, ex.failure);
			assertTrue(pending.hasPending("alice@example.com"));
			assertEquals(attempt, pending.attemptCount("alice@example.com"));
		}

		assertFalse(users.get(created.id()).orElseThrow().emailVerified());
	}

	@Test
	void verifyEmailDeletesPendingAndRateLimitsAfterExceedingMaxAttempts() {
		User created = auth.register("Alice", "alice@example.com", "Password123", "0901234567");
		for (int attempt = 0; attempt < settings.verificationMaxAttempts; attempt++) {
			assertThrows(ServiceException.class, () -> auth.verifyEmail("alice@example.com", "000000"));
		}

		ServiceException ex = assertThrows(
			ServiceException.class,
			() -> auth.verifyEmail("alice@example.com", "123456")
		);

		assertEquals(ServiceFailure.RATE_LIMITED, ex.failure);
		assertFalse(pending.hasPending("alice@example.com"));
		assertFalse(users.get(created.id()).orElseThrow().emailVerified());
	}

	@Test
	void resendVerificationStoresNewOtpAndSendsOneMailWhenOutsideCooldown() {
		auth.register("Alice", "alice@example.com", "Password123", "0901234567");
		codes.setNextCode("654321");

		auth.resendVerification("  ALICE@EXAMPLE.COM  ");

		assertEquals(2, mailer.count());
		assertEquals(new SentMail("alice@example.com", "654321", 10), mailer.last());
		assertEquals(
			codes.digest("alice@example.com", "654321"),
			pending.get("alice@example.com").orElseThrow().codeDigest()
		);
	}

	@Test
	void resendVerificationRejectsDuringCooldownWithoutSendingMail() {
		auth.register("Alice", "alice@example.com", "Password123", "0901234567");
		auth.resendVerification("alice@example.com");

		ServiceException ex = assertThrows(
			ServiceException.class,
			() -> auth.resendVerification("alice@example.com")
		);

		assertEquals(ServiceFailure.RATE_LIMITED, ex.failure);
		assertEquals(2, mailer.count());
		assertEquals(2, pending.putCount());
	}

	@Test
	void resendVerificationSilentlyIgnoresUnknownVerifiedOrInactiveAccounts() {
		users.seed(user(1L, "verified@example.com", UserRole.USER, ActiveStatus.ACTIVE, true));
		users.seed(user(2L, "inactive@example.com", UserRole.USER, ActiveStatus.INACTIVE, false));

		auth.resendVerification("unknown@example.com");
		auth.resendVerification("verified@example.com");
		auth.resendVerification("inactive@example.com");

		assertEquals(0, mailer.count());
		assertEquals(0, pending.putCount());
	}

	@Test
	void loginReturnsTokenAndUserForVerifiedActiveAccount() {
		users.seed(user(10L, "alice@example.com", UserRole.ADMIN, ActiveStatus.ACTIVE, true));

		LoginResult result = auth.login("  ALICE@EXAMPLE.COM  ", "Password123");

		assertEquals(3600L, result.expiresInSeconds());
		assertEquals(10L, result.user().id());
		assertEquals(UserRole.ADMIN, result.user().role());
		var claims = tokens.verify(result.token()).orElseThrow();
		assertEquals(10L, claims.userId());
		assertEquals(UserRole.ADMIN, claims.role());
	}

	@Test
	void loginRejectsWrongPasswordUnverifiedInactiveAndBlankWithSameError() {
		users.seed(user(1L, "active@example.com", UserRole.USER, ActiveStatus.ACTIVE, true));
		users.seed(user(2L, "unverified@example.com", UserRole.USER, ActiveStatus.ACTIVE, false));
		users.seed(user(3L, "inactive@example.com", UserRole.USER, ActiveStatus.INACTIVE, true));

		String[][] invalidAttempts = {
			{ "active@example.com", "WrongPassword" },
			{ "unverified@example.com", "Password123" },
			{ "inactive@example.com", "Password123" },
			{ null, "Password123" },
			{ "   ", "Password123" },
			{ "active@example.com", null }
		};

		for (String[] attempt : invalidAttempts) {
			ServiceException ex = assertThrows(
				ServiceException.class,
				() -> auth.login(attempt[0], attempt[1])
			);
			assertEquals(ServiceFailure.UNAUTHORIZED, ex.failure);
			assertEquals("Invalid email or password", ex.getMessage());
		}

		assertEquals(0, tokens.issueCalls());
	}

	@Test
	void loginRunsDummyHashWhenUserDoesNotExist() {
		hasher.resetCounts();

		ServiceException ex = assertThrows(
			ServiceException.class,
			() -> auth.login("nobody@example.com", "Password123")
		);

		assertEquals(ServiceFailure.UNAUTHORIZED, ex.failure);
		assertEquals("Invalid email or password", ex.getMessage());
		assertEquals(1, hasher.matchesCalls());
		assertEquals(0, tokens.issueCalls());
	}

	@Test
	void authenticateReturnsPrincipalForValidTokenAndRejectsBlankOrInvalidTokens() {
		String validToken = tokens.issue(42L, UserRole.SUPER_ADMIN);

		Principal principal = auth.authenticate("  " + validToken + "  ");
		assertEquals(new Principal(42L, UserRole.SUPER_ADMIN), principal);

		for (String badToken : new String[] { null, "", "   ", "invalid-token" }) {
			ServiceException ex = assertThrows(ServiceException.class, () -> auth.authenticate(badToken));
			assertEquals(ServiceFailure.UNAUTHORIZED, ex.failure);
		}
	}

	@Test
	void bootstrapSuperAdminCreatesVerifiedSuperAdminWithoutSendingMail() {
		boolean created = auth.bootstrapSuperAdmin("  Root@Example.COM  ", "SuperPass123", "  Root Admin  ", "+84901234567");

		assertTrue(created);
		assertEquals(1, users.size());
		User root = users.getByEmail("root@example.com").orElseThrow();
		assertEquals("Root Admin", root.fullName());
		assertEquals("0901234567", root.phone());
		assertEquals(UserRole.SUPER_ADMIN, root.role());
		assertEquals(ActiveStatus.ACTIVE, root.status());
		assertTrue(root.emailVerified());
		assertEquals(0, mailer.count());
		assertEquals(0, pending.putCount());
	}

	@Test
	void bootstrapSuperAdminReturnsFalseWhenEmailBlankOrSuperAdminAlreadyExists() {
		assertFalse(auth.bootstrapSuperAdmin(null, "SuperPass123", "Root", "0901234567"));
		assertFalse(auth.bootstrapSuperAdmin("   ", "SuperPass123", "Root", "0901234567"));
		assertEquals(0, users.size());

		users.seed(user(1L, "existing-root@example.com", UserRole.SUPER_ADMIN, ActiveStatus.ACTIVE, true));

		assertFalse(auth.bootstrapSuperAdmin("another-root@example.com", "SuperPass123", "Root2", "0901234567"));
		assertEquals(1, users.size());
		assertEquals(0, users.createCount());
		assertEquals(0, mailer.count());
	}

	@Test
	void bootstrapSuperAdminThrowsIllegalStateWhenEmailBelongsToExistingUser() {
		users.seed(user(5L, "root@example.com", UserRole.USER, ActiveStatus.ACTIVE, true));

		assertThrows(
			IllegalStateException.class,
			() -> auth.bootstrapSuperAdmin("  ROOT@EXAMPLE.COM  ", "SuperPass123", "Root", "0901234567")
		);

		assertEquals(0, users.createCount());
		assertEquals(UserRole.USER, users.get(5L).orElseThrow().role());
		assertEquals(0, mailer.count());
	}

	private static User user(long id, String email, UserRole role, ActiveStatus status, boolean emailVerified) {
		return new User(id, "Alice", email, "fast$Password123", "0901234567", role, status, emailVerified, 1_000L, 1_000L);
	}
}
