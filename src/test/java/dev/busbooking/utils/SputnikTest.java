package dev.busbooking.utils;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.time.Instant;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

class SputnikTest {

	@Test
	void unaccentStripsVietnameseDiacriticsAndHandlesNull() {
		assertNull(Sputnik.unaccent(null));
		assertEquals("", Sputnik.unaccent(""));
		assertEquals(
			"Ha Noi - Da Nang - Dak Lak - TP. Ho Chi Minh",
			Sputnik.unaccent("Hà Nội - Đà Nẵng - Đắk Lắk - TP. Hồ Chí Minh")
		);
		assertEquals("dDaaeoouAAEOOU", Sputnik.unaccent("đĐăâêôơưĂÂÊÔƠƯ"));
	}

	@Test
	void containingNormalizesTextAndEscapesLikeWildcards() {
		assertEquals("%da nang 100!%!_!!%", Sputnik.containing("  Đà Nẵng 100%_!  "));
		assertEquals("%ho chi minh%", Sputnik.containing("  Hồ Chí Minh  "));
		assertEquals("%%", Sputnik.containing("   "));
	}

	@ParameterizedTest
	@NullAndEmptySource
	@ValueSource(strings = { "   ", "\t\n\r" })
	void trimToNullReturnsNullForNullOrBlank(String input) {
		assertNull(Sputnik.trimToNull(input));
	}

	@Test
	void trimToNullTrimsNonBlankText() {
		assertEquals("Bến xe Miền Đông", Sputnik.trimToNull("  Bến xe Miền Đông \t "));
	}

	@Test
	void timeFmtLocalFormatsVietnamLocalTimeAndReturnsNullForZero() {
		assertNull(Sputnik.timeFmtLocal(0L));

		long epochMs = Instant.parse("2026-12-31T01:30:45Z").toEpochMilli();
		assertEquals("2026-12-31T08:30:45", Sputnik.timeFmtLocal(epochMs));
	}

	@Test
	void i64ToStringConvertsLongValues() {
		assertEquals("0", Sputnik.i64ToString(0L));
		assertEquals("1234567890123456789", Sputnik.i64ToString(1_234_567_890_123_456_789L));
		assertEquals("-9223372036854775808", Sputnik.i64ToString(Long.MIN_VALUE));
		assertEquals("9223372036854775807", Sputnik.i64ToString(Long.MAX_VALUE));
	}

	@Test
	void uqhashQuadAndSplitMixProduceDeterministicDistinctHashes() {
		assertEquals(Sputnik.uqhash_quad(-1L, -1L, -1L, -1L), Sputnik.uqhashQuadBoxedLong(null, null, null, null));
		assertEquals(Sputnik.uqhash_quad(10L, -1L, 1000L, -1L), Sputnik.uqhashQuadBoxedLong(10L, null, 1000L, null));
		assertNotEquals(Sputnik.uqhashQuadBoxedLong(1L, 2L, null, null), Sputnik.uqhashQuadBoxedLong(2L, 1L, null, null));
		assertNotEquals(Sputnik.uqh_sm_mix(1L), Sputnik.uqh_sm_mix(2L));
	}
}
