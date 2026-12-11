package dev.busbooking.utils;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class SnowflakeTest {

	@ParameterizedTest
	@ValueSource(longs = { 0L, 1L, 512L, Snowflake.MAX_INSTANCE_ID })
	void acceptsValidInstanceIds(long instanceId) {
		Snowflake generator = new Snowflake(instanceId);
		long id = generator.nextId();

		assertTrue(id > 0);
		assertEquals(instanceId, Snowflake.instanceOf(id));
	}

	@ParameterizedTest
	@ValueSource(longs = { -1L, -100L, Snowflake.MAX_INSTANCE_ID + 1, 2048L })
	void rejectsOutOfRangeInstanceIds(long instanceId) {
		assertThrows(IllegalArgumentException.class, () -> new Snowflake(instanceId));
	}

	@Test
	void generatesStrictlyIncreasingUniqueIdsAcrossSequenceRollover() {
		Snowflake generator = new Snowflake(42L);
		int count = 5_000;
		Set<Long> seen = new HashSet<>(count);
		long previous = 0L;

		for (int i = 0; i < count; i++) {
			long id = generator.nextId();
			assertTrue(id > previous);
			assertEquals(42L, Snowflake.instanceOf(id));
			assertTrue(seen.add(id));
			previous = id;
		}
		assertEquals(count, seen.size());
	}

	@Test
	void extractsTimestampInstanceAndSequenceFromGeneratedId() {
		Snowflake generator = new Snowflake(317L);
		long before = System.currentTimeMillis();
		long first = generator.nextId();
		long second = generator.nextId();
		long after = System.currentTimeMillis();

		long firstTs = Snowflake.timestampOf(first);
		long secondTs = Snowflake.timestampOf(second);

		assertTrue(firstTs >= before && firstTs <= after);
		assertTrue(secondTs >= firstTs && secondTs <= after);
		assertEquals(317L, Snowflake.instanceOf(first));
		assertEquals(317L, Snowflake.instanceOf(second));
		assertTrue(Snowflake.sequenceOf(first) >= 0 && Snowflake.sequenceOf(first) <= Snowflake.SEQUENCE_MASK);
		if (firstTs == secondTs) {
			assertEquals(Snowflake.sequenceOf(first) + 1, Snowflake.sequenceOf(second));
		} else {
			assertEquals(0L, Snowflake.sequenceOf(second));
		}
	}

	@Test
	void configuresGlobalGeneratorAndSupplier() {
		Snowflake previous = Snowflake.get();
		try {
			Snowflake configured = new Snowflake(7L);
			assertSame(configured, Snowflake.configureGlobal(configured));
			assertSame(configured, Snowflake.get());
			assertEquals(7L, Snowflake.instanceOf(Snowflake.supplier().getAsLong()));
		} finally {
			Snowflake.configureGlobal(previous);
		}
	}
}
