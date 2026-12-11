package dev.busbooking.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import dev.busbooking.domain.consts.ServiceFailure;
import dev.busbooking.domain.consts.UserRole;
import dev.busbooking.domain.services.ServiceException;

class AccessAndApiUtilsTest {

	@ParameterizedTest
	@CsvSource({
		"PUBLIC, USER, true",
		"PUBLIC, ADMIN, true",
		"PUBLIC, SUPER_ADMIN, true",
		"LOGGED_IN, USER, true",
		"LOGGED_IN, ADMIN, true",
		"LOGGED_IN, SUPER_ADMIN, true",
		"USER, USER, true",
		"USER, ADMIN, false",
		"USER, SUPER_ADMIN, false",
		"ADMIN, USER, false",
		"ADMIN, ADMIN, true",
		"ADMIN, SUPER_ADMIN, true",
		"SUPER_ADMIN, USER, false",
		"SUPER_ADMIN, ADMIN, false",
		"SUPER_ADMIN, SUPER_ADMIN, true"
	})
	void accessPermitsFollowsRoleMatrix(Access access, UserRole role, boolean expected) {
		assertEquals(expected, access.permits(role));
	}

	@Test
	void parseIdAcceptsPositiveLongsWithWhitespace() {
		assertEquals(1L, APIUtils.parseId("1", "id"));
		assertEquals(Long.MAX_VALUE, APIUtils.parseId("  9223372036854775807  ", "id"));
	}

	@ParameterizedTest
	@NullAndEmptySource
	@ValueSource(strings = { "   ", "abc", "12.5", "0", "-1", "9223372036854775808" })
	void parseIdRejectsNullBlankNonNumericOrNonPositiveValues(String value) {
		ServiceException ex = assertThrows(ServiceException.class, () -> APIUtils.parseId(value, "tripId"));
		assertEquals(ServiceFailure.VALIDATION_ERROR, ex.failure);
	}

	@ParameterizedTest
	@NullAndEmptySource
	@ValueSource(strings = { "   " })
	void parseOptionalIdReturnsNullForNullOrBlank(String value) {
		assertNull(APIUtils.parseOptionalId(value, "routeId"));
	}

	@Test
	void parseOptionalIdParsesPositiveLongAndRejectsInvalidNonBlankValues() {
		assertEquals(42L, APIUtils.parseOptionalId(" 42 ", "routeId"));

		assertEquals(ServiceFailure.VALIDATION_ERROR, assertThrows(ServiceException.class, () -> APIUtils.parseOptionalId("0", "routeId")).failure);
		assertEquals(ServiceFailure.VALIDATION_ERROR, assertThrows(ServiceException.class, () -> APIUtils.parseOptionalId("-7", "routeId")).failure);
		assertEquals(ServiceFailure.VALIDATION_ERROR, assertThrows(ServiceException.class, () -> APIUtils.parseOptionalId("not-a-number", "routeId")).failure);
	}
}
