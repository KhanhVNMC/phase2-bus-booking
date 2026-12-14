package dev.busbooking.domain.entities;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class SeatSetTest {

	@Test
	void emptySetHasZeroPopulationAndNoSeatsSet() {
		assertTrue(SeatSet.EMPTY.isEmpty());
		assertEquals(0, SeatSet.EMPTY.popcnt());
		assertEquals(SeatSet.EMPTY, SeatSet.of());
		assertFalse(SeatSet.EMPTY.get(0));
		assertFalse(SeatSet.EMPTY.get(63));
		assertFalse(SeatSet.EMPTY.get(64));
		assertFalse(SeatSet.EMPTY.get(127));
	}

	@Test
	void ofSetsBoundaryBitsAcrossLoAndHiWords() {
		SeatSet seats = SeatSet.of(0, 63, 64, 127);

		assertFalse(seats.isEmpty());
		assertEquals(4, seats.popcnt());
		assertEquals(1L | (1L << 63), seats.lo());
		assertEquals(1L | (1L << 63), seats.hi());
		assertTrue(seats.get(0));
		assertTrue(seats.get(63));
		assertTrue(seats.get(64));
		assertTrue(seats.get(127));
		assertFalse(seats.get(1));
		assertFalse(seats.get(62));
		assertFalse(seats.get(65));
		assertFalse(seats.get(126));
	}

	@Test
	void ofDeduplicatesRepeatedSeatIndices() {
		SeatSet seats = SeatSet.of(5, 5, 70, 70);

		assertEquals(SeatSet.of(5, 70), seats);
		assertEquals(2, seats.popcnt());
	}

	@ParameterizedTest
	@ValueSource(ints = { -1, -64, 128, 256, Integer.MIN_VALUE, Integer.MAX_VALUE })
	void rejectsSeatIndexOutOfBounds(int seat) {
		assertThrows(IllegalArgumentException.class, () -> SeatSet.of(seat));
	}

	@Test
	void intersectsDetectsOverlapInEitherWord() {
		SeatSet base = SeatSet.of(1, 63, 64, 120);

		assertTrue(base.intersects(SeatSet.of(63)));
		assertTrue(base.intersects(SeatSet.of(64)));
		assertFalse(base.intersects(SeatSet.of(0, 62, 65, 127)));
		assertFalse(base.intersects(SeatSet.EMPTY));
		assertFalse(SeatSet.EMPTY.intersects(base));
	}

	@Test
	void containsAllChecksSubsetAcrossBothWords() {
		SeatSet full = SeatSet.of(0, 12, 63, 64, 99, 127);

		assertTrue(full.containsAll(SeatSet.EMPTY));
		assertTrue(full.containsAll(full));
		assertTrue(full.containsAll(SeatSet.of(0, 63, 64, 127)));
		assertFalse(full.containsAll(SeatSet.of(0, 65)));
		assertFalse(full.containsAll(SeatSet.of(1, 64)));
	}

	@Test
	void orAndAndNotPerformSetAlgebraAcrossBothWords() {
		SeatSet left = SeatSet.of(0, 10, 63, 64, 100);
		SeatSet right = SeatSet.of(10, 64, 127);

		assertEquals(SeatSet.of(0, 10, 63, 64, 100, 127), left.or(right));
		assertEquals(SeatSet.of(10, 64), left.and(right));
		assertEquals(SeatSet.of(0, 63, 100), left.andNot(right));
		assertEquals(SeatSet.EMPTY, left.andNot(left));
	}
}
