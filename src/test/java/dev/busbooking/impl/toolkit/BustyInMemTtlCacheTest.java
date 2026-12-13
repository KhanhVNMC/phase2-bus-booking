package dev.busbooking.impl.toolkit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class BustyInMemTtlCacheTest {

	@Test
	void putGetBustAndGetOrPutDefaultRespectLiveEntries() {
		BustyInMemTtlCache<String, String> cache = new BustyInMemTtlCache<>(1_000);

		assertNull(cache.get("missing"));
		assertFalse(cache.bust("missing"));

		assertEquals("v1", cache.put("k1", "v1", 5_000));
		assertEquals("v1", cache.get("k1"));
		assertEquals("v1", cache.getOrPutDefault("k1", "v2", 5_000));
		assertEquals("v3", cache.getOrPutDefault("k2", "v3", 5_000));
		assertEquals("v3", cache.get("k2"));

		assertTrue(cache.bust("k1"));
		assertNull(cache.get("k1"));
		assertFalse(cache.bust("k1"));
	}

	@Test
	void expiredEntriesReturnNullAndCanBeReplaced() throws InterruptedException {
		BustyInMemTtlCache<String, String> cache = new BustyInMemTtlCache<>(10);

		cache.put("short", "old", 20);
		Thread.sleep(40);

		assertNull(cache.get("short"));
		assertFalse(cache.bust("short"));
		assertEquals("fresh", cache.getOrPutDefault("short", "fresh", 5_000));
		assertEquals("fresh", cache.get("short"));
	}

	@Test
	void hugeTtlDoesNotOverflowIntoExpiredTimestamp() {
		BustyInMemTtlCache<String, String> cache = new BustyInMemTtlCache<>(1_000);

		cache.put("forever", "alive", Long.MAX_VALUE);
		assertEquals("alive", cache.get("forever"));
	}
}
