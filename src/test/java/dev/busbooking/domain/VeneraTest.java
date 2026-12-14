package dev.busbooking.domain;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.Instant;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import dev.busbooking.domain.consts.ServiceFailure;
import dev.busbooking.domain.services.ServiceException;

class VeneraTest {

	@Test
	void requireTextTrimsValidInputUpToMaxLength() {
		assertEquals("Hanoi", Venera.requireText("  Hanoi  ", "city", 5));
	}

	@ParameterizedTest
	@NullAndEmptySource
	@ValueSource(strings = { "   ", "\t\n" })
	void requireTextRejectsNullOrBlank(String input) {
		ServiceException ex = assertThrows(ServiceException.class, () -> Venera.requireText(input, "name", 50));
		assertEquals(ServiceFailure.VALIDATION_ERROR, ex.failure);
	}

	@Test
	void requireTextRejectsOverMaxLengthAndControlCharacters() {
		ServiceException tooLong = assertThrows(ServiceException.class, () -> Venera.requireText("abcdef", "name", 5));
		assertEquals(ServiceFailure.VALIDATION_ERROR, tooLong.failure);

		ServiceException withNewline = assertThrows(ServiceException.class, () -> Venera.requireText("ab\ncd", "name", 20));
		assertEquals(ServiceFailure.VALIDATION_ERROR, withNewline.failure);

		ServiceException withDel = assertThrows(ServiceException.class, () -> Venera.requireText("ab\u007Fcd", "name", 20));
		assertEquals(ServiceFailure.VALIDATION_ERROR, withDel.failure);
	}

	@Test
	void requireEmailTrimsAndLowercasesValidEmail() {
		assertEquals("user.name+1@example.com", Venera.requireEmail("  User.Name+1@Example.COM  ", "email"));
	}

	@ParameterizedTest
	@NullAndEmptySource
	@ValueSource(strings = { "   ", "plain", "user@domain", "@domain.com", "user@.com", "user name@example.com" })
	void requireEmailRejectsInvalidFormat(String email) {
		ServiceException ex = assertThrows(ServiceException.class, () -> Venera.requireEmail(email, "email"));
		assertEquals(ServiceFailure.VALIDATION_ERROR, ex.failure);
	}

	@Test
	void requireEmailRejectsLengthOver100Characters() {
		String overLimit = "a".repeat(89) + "@example.com";
		assertEquals(101, overLimit.length());

		ServiceException ex = assertThrows(ServiceException.class, () -> Venera.requireEmail(overLimit, "email"));
		assertEquals(ServiceFailure.VALIDATION_ERROR, ex.failure);
	}

	@ParameterizedTest
	@CsvSource({
		"0912345678, 0912345678",
		"+84 912.345-678, 0912345678",
		"+841234567890, 01234567890",
		"028 3822 1234, 02838221234"
	})
	void requirePhoneNormalizesVietnameseNumbers(String input, String expected) {
		assertEquals(expected, Venera.requirePhone(input, "phone"));
	}

	@ParameterizedTest
	@NullAndEmptySource
	@ValueSource(strings = {
		"   ",
		"84912345678",
		"091234567",
		"091234567890",
		"1912345678",
		"09123abcde",
		"0912 345 678 901 2345"
	})
	void requirePhoneRejectsInvalidOrTooLongNumbers(String phone) {
		ServiceException ex = assertThrows(ServiceException.class, () -> Venera.requirePhone(phone, "phone"));
		assertEquals(ServiceFailure.VALIDATION_ERROR, ex.failure);
	}

	@Test
	void requireRangeAcceptsInclusiveBoundsAndRejectsOutsideOrNull() {
		assertEquals(1, Venera.requireRange(1, "qty", 1, 6));
		assertEquals(6, Venera.requireRange(6, "qty", 1, 6));

		assertEquals(ServiceFailure.VALIDATION_ERROR, assertThrows(ServiceException.class, () -> Venera.requireRange(null, "qty", 1, 6)).failure);
		assertEquals(ServiceFailure.VALIDATION_ERROR, assertThrows(ServiceException.class, () -> Venera.requireRange(0, "qty", 1, 6)).failure);
		assertEquals(ServiceFailure.VALIDATION_ERROR, assertThrows(ServiceException.class, () -> Venera.requireRange(7, "qty", 1, 6)).failure);
	}

	@ParameterizedTest
	@NullAndEmptySource
	@ValueSource(strings = { "   " })
	void parseTimeReturnsNullForNullOrBlank(String input) {
		assertNull(Venera.parseTime(input, "departureTime"));
	}

	@Test
	void parseTimeParsesVietnamLocalDateTimeAndRejectsMalformedInput() {
		long expected = Instant.parse("2026-12-31T01:30:00Z").toEpochMilli();
		assertEquals(expected, Venera.parseTime(" 2026-12-31T08:30:00 ", "departureTime"));

		ServiceException badSpace = assertThrows(ServiceException.class, () -> Venera.parseTime("2026-12-31 08:30:00", "departureTime"));
		assertEquals(ServiceFailure.VALIDATION_ERROR, badSpace.failure);

		ServiceException withZone = assertThrows(ServiceException.class, () -> Venera.parseTime("2026-12-31T08:30:00Z", "departureTime"));
		assertEquals(ServiceFailure.VALIDATION_ERROR, withZone.failure);
	}

	@ParameterizedTest
	@NullAndEmptySource
	@ValueSource(strings = { "   " })
	void dayWindowReturnsNullForNullOrBlank(String input) {
		assertNull(Venera.dayWindow(input, "departureDate"));
	}

	@Test
	void dayWindowReturnsVietnam24HourRangeAndRejectsMalformedDate() {
		long dayStart = Instant.parse("2026-12-30T17:00:00Z").toEpochMilli();
		assertArrayEquals(new long[] { dayStart, dayStart + 86_400_000L }, Venera.dayWindow(" 2026-12-31 ", "departureDate"));

		ServiceException ex = assertThrows(ServiceException.class, () -> Venera.dayWindow("31-12-2026", "departureDate"));
		assertEquals(ServiceFailure.VALIDATION_ERROR, ex.failure);
	}
}
