package dev.busbooking.integration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import dev.busbooking.composition.RedisRuntime;
import dev.busbooking.domain.consts.BookingStatus;
import dev.busbooking.domain.consts.SeatsType;
import dev.busbooking.domain.consts.TripStatus;
import dev.busbooking.domain.entities.Booking;
import dev.busbooking.domain.entities.SeatSet;
import dev.busbooking.domain.entities.Trip;
import dev.busbooking.domain.entities.TripPublicView;
import dev.busbooking.domain.repos.durable.ITripPublicViewRepository;
import dev.busbooking.impl.repos.cached.CacheTicketingBookingRepository;
import dev.busbooking.impl.repos.cached.CacheTicketingTripRepository;
import dev.busbooking.impl.repos.cached.CachedTripPublicViewRepository;
import dev.busbooking.impl.repos.cached.TripCacheInvalidationQueue;
import dev.busbooking.impl.toolkit.RedisDict;
import dev.busbooking.impl.toolkit.RedisLeaseDispenser;
import dev.busbooking.impl.toolkit.RedisLeaseDispenser.RedisLease;
import dev.busbooking.integration.IntegrationTestSupport.CleanupTracker;
import dev.busbooking.integration.IntegrationTestSupport.IntegrationSettings;
import dev.busbooking.support.InMemoryBookingRepository;
import dev.busbooking.support.InMemoryTripRepository;
import dev.busbooking.utils.Snowflake;
import redis.clients.jedis.RedisClient;

class TripCacheRedisIT {
	private static RedisRuntime redis;

	private String tag;
	private CleanupTracker tracker;

	@BeforeAll
	static void startRedis() {
		redis = IntegrationTestSupport.requireRedis();
		boolean supports84 = IntegrationTestSupport.supportsRedis84ConditionalCommands(redis.client());
		if (!supports84) {
			redis.close();
			redis = null;
		}
		Assumptions.assumeTrue(supports84, "Redis >= 8.4 is required for SET IFEQ and DELEX IFEQ commands");
	}

	@AfterAll
	static void stopRedis() {
		if (redis != null) {
			redis.close();
		}
	}

	@BeforeEach
	void setUp() {
		tag = IntegrationTestSupport.newTag();
		tracker = new CleanupTracker();
	}

	@AfterEach
	void tearDown() {
		if (redis != null) {
			tracker.cleanupRedis(redis.client());
		}
	}

	@Test
	void redisDictConditionalCompareAndSwapOperations() {
		String prefix = "janitor:it:dict:" + tag;
		RedisDict<String> dict = new RedisDict<>(redis.client(), prefix, String.class);
		tracker.trackRedisKey(prefix + ":k1");

		assertTrue(dict.putIfAbsent("k1", "v1", Duration.ofSeconds(30)));
		assertFalse(dict.putIfAbsent("k1", "v2", Duration.ofSeconds(30)));

		assertFalse(dict.renewIfEquals("k1", "wrong", Duration.ofSeconds(30)));
		assertTrue(dict.renewIfEquals("k1", "v1", Duration.ofSeconds(30)));

		assertFalse(dict.replaceIfEquals("k1", "wrong", "v2", Duration.ofSeconds(30)));
		assertTrue(dict.replaceIfEquals("k1", "v1", "v2", Duration.ofSeconds(30)));
		assertEquals("v2", dict.get("k1"));

		assertFalse(dict.removeIfEquals("k1", "v1"));
		assertEquals("v2", dict.get("k1"));
		assertTrue(dict.removeIfEquals("k1", "v2"));
		assertNull(dict.get("k1"));
	}

	@Test
	void redisLeaseDispenserGrantsLeaseToSingleContenderAtATime() throws Exception {
		String prefix = "janitor:it:lease:" + tag;
		RedisLeaseDispenser dispenser = new RedisLeaseDispenser(redis.client(), prefix, Duration.ofSeconds(10));
		tracker.trackRedisKey(prefix + ":trip-1");

		int threads = 4;
		CountDownLatch ready = new CountDownLatch(threads);
		CountDownLatch start = new CountDownLatch(1);
		ExecutorService pool = Executors.newFixedThreadPool(threads);
		List<RedisLease> acquired = new ArrayList<>();
		try {
			List<Future<RedisLease>> futures = new ArrayList<>(threads);
			for (int i = 0; i < threads; i++) {
				Callable<RedisLease> attempt = () -> {
					ready.countDown();
					assertTrue(start.await(10, TimeUnit.SECONDS));
					return dispenser.acquireNow("trip-1");
				};
				futures.add(pool.submit(attempt));
			}
			assertTrue(ready.await(10, TimeUnit.SECONDS));
			start.countDown();
			for (Future<RedisLease> future : futures) {
				RedisLease lease = future.get(10, TimeUnit.SECONDS);
				if (lease != null) {
					acquired.add(lease);
				}
			}
		} finally {
			pool.shutdownNow();
			assertTrue(pool.awaitTermination(10, TimeUnit.SECONDS));
		}

		assertEquals(1, acquired.size());
		RedisLease winner = acquired.getFirst();
		try {
			assertTrue(winner.renew());
		} finally {
			winner.close();
		}

		try (RedisLease next = dispenser.acquireNow("trip-1")) {
			assertNotNull(next);
		}
	}

	@Test
	void tripReadsFallBackToDatabaseWhenRedisDisconnects() throws Exception {
		long first = Snowflake.get().nextId();
		long second = Snowflake.get().nextId();
		TripPublicView a = sampleView(first);
		TripPublicView b = sampleView(second);
		CountingTripViewRepo db = new CountingTripViewRepo(Map.of(first, a, second, b));
		// Accept the client connection then immediately drop it, leaving shared Redis alone.
		try (var socket = new java.net.ServerSocket(0, 1, java.net.InetAddress.getByName("127.0.0.1"));
			 var client = RedisClient.create("127.0.0.1", socket.getLocalPort())) {
			Thread drop = Thread.startVirtualThread(() -> {
				try {
					socket.accept().close();
				} catch (java.io.IOException e) {
					throw new java.io.UncheckedIOException(e);
				}
			});
			var cached = new CachedTripPublicViewRepository(IntegrationTestSupport.defaultSettings(), client, db);
			assertEquals(List.of(b, a), cached.getMany(List.of(second, first, second, -1L)));
			drop.join(2000);
			assertFalse(drop.isAlive());
			assertEquals(List.of(a), cached.getMany(List.of(first)));
			assertEquals(2, db.getManyCalls.get());
		}
	}

	@Test
	void cachedTripPublicViewRepositoryRehydratesOnMissAndServesSubsequentHit() {
		long tripId = Snowflake.get().nextId();
		trackTripCacheKeys(tripId);

		TripPublicView sample = sampleView(tripId);
		CountingTripViewRepo db = new CountingTripViewRepo(Map.of(tripId, sample));
		CachedTripPublicViewRepository cached = new CachedTripPublicViewRepository(
			IntegrationTestSupport.defaultSettings(),
			redis.client(),
			db
		);

		List<TripPublicView> first = cached.getMany(List.of(tripId));
		List<TripPublicView> second = cached.getMany(List.of(tripId));

		assertEquals(List.of(sample), first);
		assertEquals(List.of(sample), second);
		assertEquals(1, db.getManyCalls.get());
	}

	@Test
	void cachedTripPublicViewRepositoryCachesSearchIdsOnlyWhenEnabled() {
		long tripId = Snowflake.get().nextId();
		TripPublicView sample = sampleView(tripId);

		IntegrationSettings enabledSettings = IntegrationTestSupport.defaultSettings();
		enabledSettings.searchIdCacheEnabled = true;
		CountingTripViewRepo cachedDb = new CountingTripViewRepo(Map.of(tripId, sample));
		CachedTripPublicViewRepository cachedRepo = new CachedTripPublicViewRepository(enabledSettings, redis.client(), cachedDb);

		assertEquals(List.of(tripId), cachedRepo.searchIds(1L, 2L, 100L, 200L));
		assertEquals(List.of(tripId), cachedRepo.searchIds(1L, 2L, 100L, 200L));
		assertEquals(1, cachedDb.searchIdsCalls.get());
		assertEquals(List.of(tripId), cachedRepo.searchIds(1L, 3L, 100L, 200L));
		assertEquals(2, cachedDb.searchIdsCalls.get());

		IntegrationSettings disabledSettings = IntegrationTestSupport.defaultSettings();
		disabledSettings.searchIdCacheEnabled = false;
		CountingTripViewRepo uncachedDb = new CountingTripViewRepo(Map.of(tripId, sample));
		CachedTripPublicViewRepository uncachedRepo = new CachedTripPublicViewRepository(disabledSettings, redis.client(), uncachedDb);

		assertEquals(List.of(tripId), uncachedRepo.searchIds(1L, 2L, 100L, 200L));
		assertEquals(List.of(tripId), uncachedRepo.searchIds(1L, 2L, 100L, 200L));
		assertEquals(2, uncachedDb.searchIdsCalls.get());
	}

	@Test
	void invalidationQueueAndCacheDecoratorsEvictPremiumAndEconomyEntries() throws Exception {
		long premiumTripId = Snowflake.get().nextId();
		long economyTripId = Snowflake.get().nextId();
		trackTripCacheKeys(premiumTripId);
		trackTripCacheKeys(economyTripId);

		IntegrationSettings settings = IntegrationTestSupport.defaultSettings();
		settings.tripCacheFlushWindowMs = 50;
		settings.tripCachePremiumSpinMs = 300;

		TripPublicView premiumView = sampleView(premiumTripId);
		TripPublicView economyView = sampleView(economyTripId);
		CountingTripViewRepo db = new CountingTripViewRepo(Map.of(premiumTripId, premiumView, economyTripId, economyView));
		CachedTripPublicViewRepository cached = new CachedTripPublicViewRepository(settings, redis.client(), db);

		cached.getMany(List.of(premiumTripId, economyTripId));
		assertTrue(redis.client().exists(CachedTripPublicViewRepository.VIEW_PREFIX + ":" + premiumTripId));
		assertTrue(redis.client().exists(CachedTripPublicViewRepository.VIEW_PREFIX + ":" + economyTripId));

		InMemoryTripRepository backingTrips = new InMemoryTripRepository();
		backingTrips.seed(premiumView.trip());
		InMemoryBookingRepository backingBookings = new InMemoryBookingRepository();

		try (TripCacheInvalidationQueue queue = new TripCacheInvalidationQueue(settings, redis.client())) {
			CacheTicketingTripRepository ticketingTrips = new CacheTicketingTripRepository(backingTrips, queue);
			CacheTicketingBookingRepository ticketingBookings = new CacheTicketingBookingRepository(backingBookings, queue);

			long now = System.currentTimeMillis();
			assertTrue(ticketingTrips.update(premiumView.trip(), now));
			assertFalse(redis.client().exists(CachedTripPublicViewRepository.VIEW_PREFIX + ":" + premiumTripId));

			Booking booking = new Booking(
				Snowflake.get().nextId(),
				"BK-" + tag,
				1L,
				economyTripId,
				"Alice",
				"0901234567",
				150_000L,
				SeatSet.EMPTY,
				1,
				150_000L,
				BookingStatus.PAYMENT_HOLDING,
				now,
				0L,
				0L
			);
			ticketingBookings.reserve(booking, SeatsType.OPEN_SEATING);

			String economyKey = CachedTripPublicViewRepository.VIEW_PREFIX + ":" + economyTripId;
			long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
			while (redis.client().exists(economyKey) && System.nanoTime() < deadline) {
				Thread.sleep(25);
			}
			assertFalse(redis.client().exists(economyKey));
		}
	}

	private void trackTripCacheKeys(long tripId) {
		tracker.trackRedisKey(CachedTripPublicViewRepository.VIEW_PREFIX + ":" + tripId);
		tracker.trackRedisKey(CachedTripPublicViewRepository.LEASE_PREFIX + ":" + tripId);
	}

	private static TripPublicView sampleView(long tripId) {
		long now = System.currentTimeMillis();
		long dep = now + 3 * 60 * 60_000L;
		Trip trip = new Trip(
			tripId,
			10L,
			20L,
			dep,
			dep + 2 * 60 * 60_000L,
			150_000L,
			SeatsType.OPEN_SEATING,
			TripStatus.SCHEDULED,
			now,
			15,
			40,
			List.of(),
			0,
			SeatSet.EMPTY
		);
		return new TripPublicView(trip, "Ha Noi", "Da Nang", 720, "Coach", 40, "Futa");
	}

	private static final class CountingTripViewRepo implements ITripPublicViewRepository {
		private final Map<Long, TripPublicView> views;
		final AtomicInteger getManyCalls = new AtomicInteger();
		final AtomicInteger searchIdsCalls = new AtomicInteger();

		CountingTripViewRepo(Map<Long, TripPublicView> views) {
			this.views = views;
		}

		@Override
		public List<TripPublicView> getMany(List<Long> tripIds) {
			getManyCalls.incrementAndGet();
			return tripIds.stream().map(views::get).filter(Objects::nonNull).toList();
		}

		@Override
		public List<Long> searchIds(Long originId, Long destinationId, Long departureFrom, Long departureTo) {
			searchIdsCalls.incrementAndGet();
			return List.copyOf(views.keySet());
		}
	}
}
