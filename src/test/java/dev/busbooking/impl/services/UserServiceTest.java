package dev.busbooking.impl.services;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import dev.busbooking.domain.consts.ActiveStatus;
import dev.busbooking.domain.consts.ServiceFailure;
import dev.busbooking.domain.consts.UserRole;
import dev.busbooking.domain.entities.User;
import dev.busbooking.domain.services.ServiceException;
import dev.busbooking.support.InMemoryUserRepository;
import dev.busbooking.utils.Snowflake;

class UserServiceTest {
	private InMemoryUserRepository users;
	private UserService userService;

	@BeforeAll
	static void configureSnowflake() {
		Snowflake.configureGlobal(new Snowflake(0));
	}

	@BeforeEach
	void setUp() {
		users = new InMemoryUserRepository();
		userService = new UserService(users);
	}

	@Test
	void getProfileReturnsExistingUserAndRejectsMissingUser() {
		User seeded = users.seed(user(1L, "alice@example.com", UserRole.USER, ActiveStatus.ACTIVE, true));

		assertEquals(seeded, userService.getProfile(1L));

		ServiceException ex = assertThrows(ServiceException.class, () -> userService.getProfile(999L));
		assertEquals(ServiceFailure.UNAUTHORIZED, ex.failure);
	}

	@Test
	void updateProfileUpdatesNormalizedNameAndPhonePreservingIdentityAndStatus() {
		User seeded = users.seed(user(1L, "alice@example.com", UserRole.ADMIN, ActiveStatus.ACTIVE, true));

		User updated = userService.updateProfile(1L, "  Alice Updated  ", "+84 912.345-678");

		assertEquals("Alice Updated", updated.fullName());
		assertEquals("0912345678", updated.phone());
		assertEquals(seeded.email(), updated.email());
		assertEquals(seeded.passwordHash(), updated.passwordHash());
		assertEquals(seeded.role(), updated.role());
		assertEquals(seeded.status(), updated.status());
		assertEquals(seeded.emailVerified(), updated.emailVerified());
		assertEquals(seeded.createdAt(), updated.createdAt());
		assertTrue(updated.updatedAt() >= seeded.updatedAt());
		assertEquals(updated, users.get(1L).orElseThrow());
	}

	@Test
	void updateProfileRejectsInvalidInputsWithoutModifyingStoredUser() {
		User original = users.seed(user(1L, "alice@example.com", UserRole.USER, ActiveStatus.ACTIVE, true));
		String[][] invalidCases = {
			{ null, "0901234567" },
			{ "   ", "0901234567" },
			{ "a".repeat(101), "0901234567" },
			{ "Alice\nBad", "0901234567" },
			{ "Alice", null },
			{ "Alice", "   " },
			{ "Alice", "+14155552671" },
			{ "Alice", "09123" }
		};

		for (String[] input : invalidCases) {
			ServiceException ex = assertThrows(
				ServiceException.class,
				() -> userService.updateProfile(1L, input[0], input[1])
			);
			assertEquals(ServiceFailure.VALIDATION_ERROR, ex.failure);
		}

		assertEquals(0, users.updateCount());
		assertEquals(original, users.get(1L).orElseThrow());
	}

	@Test
	void updateProfileRejectsMissingUserWithoutUpdatingRepo() {
		ServiceException ex = assertThrows(
			ServiceException.class,
			() -> userService.updateProfile(999L, "Alice", "0901234567")
		);

		assertEquals(ServiceFailure.UNAUTHORIZED, ex.failure);
		assertEquals(0, users.updateCount());
	}

	@Test
	void changeRolePromotesVerifiedActiveUserAndDemotesAdmin() {
		users.seed(user(1L, "root@example.com", UserRole.SUPER_ADMIN, ActiveStatus.ACTIVE, true));
		users.seed(user(2L, "employee@example.com", UserRole.USER, ActiveStatus.ACTIVE, true));
		users.seed(user(3L, "inactive-admin@example.com", UserRole.ADMIN, ActiveStatus.INACTIVE, false));

		User promoted = userService.changeRole(1L, 2L, UserRole.ADMIN);
		assertEquals(UserRole.ADMIN, promoted.role());
		assertEquals(UserRole.ADMIN, users.get(2L).orElseThrow().role());

		User demoted = userService.changeRole(1L, 2L, UserRole.USER);
		assertEquals(UserRole.USER, demoted.role());
		assertEquals(UserRole.USER, users.get(2L).orElseThrow().role());

		User demotedInactive = userService.changeRole(1L, 3L, UserRole.USER);
		assertEquals(UserRole.USER, demotedInactive.role());
		assertEquals(UserRole.USER, users.get(3L).orElseThrow().role());
	}

	@Test
	void changeRoleRejectsMissingOrUnauthorizedActorsWithoutUpdatingRepo() {
		users.seed(user(2L, "user@example.com", UserRole.USER, ActiveStatus.ACTIVE, true));
		users.seed(user(3L, "admin@example.com", UserRole.ADMIN, ActiveStatus.ACTIVE, true));
		users.seed(user(4L, "inactive-root@example.com", UserRole.SUPER_ADMIN, ActiveStatus.INACTIVE, true));
		users.seed(user(10L, "target@example.com", UserRole.USER, ActiveStatus.ACTIVE, true));

		ServiceException missingActor = assertThrows(
			ServiceException.class,
			() -> userService.changeRole(999L, 10L, UserRole.ADMIN)
		);
		assertEquals(ServiceFailure.UNAUTHORIZED, missingActor.failure);

		for (long actorId : new long[] { 2L, 3L, 4L }) {
			ServiceException ex = assertThrows(
				ServiceException.class,
				() -> userService.changeRole(actorId, 10L, UserRole.ADMIN)
			);
			assertEquals(ServiceFailure.FORBIDDEN, ex.failure);
		}

		assertEquals(0, users.updateCount());
		assertEquals(UserRole.USER, users.get(10L).orElseThrow().role());
	}

	@Test
	void changeRoleRejectsNullOrSuperAdminTargetRoleWithoutUpdatingRepo() {
		users.seed(user(1L, "root@example.com", UserRole.SUPER_ADMIN, ActiveStatus.ACTIVE, true));
		users.seed(user(2L, "target@example.com", UserRole.USER, ActiveStatus.ACTIVE, true));

		for (UserRole invalidRole : new UserRole[] { null, UserRole.SUPER_ADMIN }) {
			ServiceException ex = assertThrows(
				ServiceException.class,
				() -> userService.changeRole(1L, 2L, invalidRole)
			);
			assertEquals(ServiceFailure.VALIDATION_ERROR, ex.failure);
		}

		assertEquals(0, users.updateCount());
		assertEquals(UserRole.USER, users.get(2L).orElseThrow().role());
	}

	@Test
	void changeRoleRejectsMissingTargetWithoutUpdatingRepo() {
		users.seed(user(1L, "root@example.com", UserRole.SUPER_ADMIN, ActiveStatus.ACTIVE, true));

		ServiceException ex = assertThrows(
			ServiceException.class,
			() -> userService.changeRole(1L, 999L, UserRole.ADMIN)
		);

		assertEquals(ServiceFailure.NOT_FOUND, ex.failure);
		assertEquals(0, users.updateCount());
	}

	@Test
	void changeRoleForbidsModifyingAnySuperAdminIncludingSelf() {
		users.seed(user(1L, "root1@example.com", UserRole.SUPER_ADMIN, ActiveStatus.ACTIVE, true));
		users.seed(user(2L, "root2@example.com", UserRole.SUPER_ADMIN, ActiveStatus.ACTIVE, true));

		ServiceException selfChange = assertThrows(
			ServiceException.class,
			() -> userService.changeRole(1L, 1L, UserRole.USER)
		);
		ServiceException otherRootChange = assertThrows(
			ServiceException.class,
			() -> userService.changeRole(1L, 2L, UserRole.ADMIN)
		);

		assertEquals(ServiceFailure.FORBIDDEN, selfChange.failure);
		assertEquals(ServiceFailure.FORBIDDEN, otherRootChange.failure);
		assertEquals(0, users.updateCount());
		assertEquals(UserRole.SUPER_ADMIN, users.get(1L).orElseThrow().role());
		assertEquals(UserRole.SUPER_ADMIN, users.get(2L).orElseThrow().role());
	}

	@Test
	void changeRoleRejectsPromotingUnverifiedOrInactiveTargetWithoutUpdatingRepo() {
		users.seed(user(1L, "root@example.com", UserRole.SUPER_ADMIN, ActiveStatus.ACTIVE, true));
		users.seed(user(2L, "unverified@example.com", UserRole.USER, ActiveStatus.ACTIVE, false));
		users.seed(user(3L, "inactive@example.com", UserRole.USER, ActiveStatus.INACTIVE, true));

		for (long targetId : new long[] { 2L, 3L }) {
			ServiceException ex = assertThrows(
				ServiceException.class,
				() -> userService.changeRole(1L, targetId, UserRole.ADMIN)
			);
			assertEquals(ServiceFailure.ACCOUNT_NOT_ELIGIBLE, ex.failure);
		}

		assertEquals(0, users.updateCount());
		assertEquals(UserRole.USER, users.get(2L).orElseThrow().role());
		assertEquals(UserRole.USER, users.get(3L).orElseThrow().role());
	}

	private static User user(long id, String email, UserRole role, ActiveStatus status, boolean emailVerified) {
		return new User(id, "Alice", email, "fast$Password123", "0901234567", role, status, emailVerified, 1_000L, 1_000L);
	}
}
