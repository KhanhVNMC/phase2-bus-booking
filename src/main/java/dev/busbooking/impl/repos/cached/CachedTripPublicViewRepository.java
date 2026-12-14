package dev.busbooking.impl.repos.cached;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;

import dev.busbooking.domain.settings.ITripCacheSettings;
import dev.busbooking.domain.consts.ServiceFailure;
import dev.busbooking.domain.entities.TripPublicView;
import dev.busbooking.impl.toolkit.BustyInMemTtlCache;
import dev.busbooking.impl.toolkit.RedisDict;
import dev.busbooking.impl.toolkit.RedisLeaseDispenser;
import dev.busbooking.impl.toolkit.RedisLeaseDispenser.RedisLease;
import dev.busbooking.utils.Sputnik;
import dev.busbooking.domain.repos.durable.ITripPublicViewRepository;
import dev.busbooking.domain.services.ServiceException;
import redis.clients.jedis.RedisClient;
import redis.clients.jedis.exceptions.JedisException;

// reads never lock: whatever redis has is served as is
// a miss takes the trip's rebuild lease (one per trip, across all instances), rebuilds from the db, releases
// everyone else polls redis until the value shows up, or gives up with 503
public class CachedTripPublicViewRepository implements ITripPublicViewRepository {
	public static final String VIEW_PREFIX = "janitor:tripview";
	public static final String LEASE_PREFIX = "janitor:tripview:lease";
	private static final int REHYDRATE_CHUNK = 500;
	private static final long RETRY_DELAY_MS = 5_000;
	private final AtomicLong retryAt = new AtomicLong();
	
	private final ITripPublicViewRepository database;
	private final RedisDict<TripPublicView> cachedPublicViews;
	private final RedisLeaseDispenser rehydrateLeases;
	
	private final BustyInMemTtlCache<Long, List<Long>> tripIdsByCriteria;
	
	private final Duration viewTtl;
	private final long waitTimeoutMs;
	private final long waitPollMs;
	
	public CachedTripPublicViewRepository(ITripCacheSettings settings, RedisClient redisClient, ITripPublicViewRepository database) {
		this.database = database;
		this.cachedPublicViews = new RedisDict<>(redisClient, VIEW_PREFIX, TripPublicView.class);
		this.viewTtl = Duration.ofSeconds(settings.getTripCacheTtlSeconds());
		this.rehydrateLeases = new RedisLeaseDispenser(redisClient, LEASE_PREFIX, Duration.ofMillis(settings.getTripCacheLeaseTtlMs()));
		this.waitTimeoutMs = settings.getTripCacheWaitTimeoutMs();
		this.waitPollMs = settings.getTripCacheWaitPollMs();
		if (settings.isSearchIdCacheEnabled()) {
			this.tripIdsByCriteria = new BustyInMemTtlCache<>(1_000); // 1s ceiling for put & sweep
		} else {
			this.tripIdsByCriteria = null;
		}
	}
	
	@Override
	public List<Long> searchIds(Long originId, Long destinationId, Long departureFrom, Long departureTo) {
		if (this.tripIdsByCriteria != null) {
			final long critKey = Sputnik.uqhashQuadBoxedLong(originId, destinationId, departureFrom, departureTo);
			List<Long> cached = tripIdsByCriteria.get(critKey);
			if (cached != null) {
				return cached; // a hit, not ttl'ed yet
			}
			// rehydrate it from the db
			return tripIdsByCriteria.put(critKey, database.searchIds(
				originId, destinationId, departureFrom, departureTo
			), viewTtl.toMillis());
		}
		// no cache, straight up
		return database.searchIds(originId, destinationId, departureFrom, departureTo);
	}
	
	@Override
	public List<TripPublicView> getMany(List<Long> tripIds) {
		final LinkedHashSet<Long> uniqueTrips = new LinkedHashSet<>(tripIds);  // make sure no dupes
		if (uniqueTrips.isEmpty()) return List.of();
		long retry = retryAt.get();
		long now = System.currentTimeMillis();
		// During an outage only one caller probes Redis each interval.
		if (retry != 0 && (now < retry || !retryAt.compareAndSet(retry, now + RETRY_DELAY_MS))) {
			return database.getMany(List.copyOf(uniqueTrips));
		}
		try {
			List<TripPublicView> views = readCached(uniqueTrips);
			if (retry != 0 && retryAt.compareAndSet(now + RETRY_DELAY_MS, 0)) {
				System.err.println("[TRIP CACHE] Redis reads restored");
			}
			return views;
		} catch (JedisException e) {
			// A failed MGET, lease, publish or release must not take down trip reads.
			if (retryAt.compareAndSet(0, System.currentTimeMillis() + RETRY_DELAY_MS) || retry != 0) {
				System.err.println("[TRIP CACHE] PostgreSQL fallback: " + e.getClass().getSimpleName());
			}
			return database.getMany(List.copyOf(uniqueTrips));
		}
	}

	private List<TripPublicView> readCached(Set<Long> uniqueTrips) {
		final long giveupTimestamp = System.currentTimeMillis() + this.waitTimeoutMs;
		
		Map<Long, TripPublicView> foundViews = new HashMap<>();
		Set<Long> nonexistentTrips = new HashSet<>();
		List<Long> pendingTrips = new ArrayList<>(uniqueTrips);
		do {
			// plain read from redis, no lock needed, just read
			List<TripPublicView> cachedViews = cachedPublicViews.getAll(toKeys(pendingTrips));
			for (int i = 0; i < pendingTrips.size(); ++i) {
				if (cachedViews.get(i) != null) {
					foundViews.put(pendingTrips.get(i), cachedViews.get(i));
				}
			}
			pendingTrips.removeAll(foundViews.keySet());
			if (pendingTrips.isEmpty()) { // happy path, yay, no misses
				break;
			}
			// rebuild misses that nobody else is rebuilding, ~500 at at time to prevent lock exhaustion
			// why? because of how rehydration works, it obtains the locks of EVERYTHING passed to it first, then water them
			// if you pass like a gazillion trips at once, the time spent locking could be WAY past 2s, rendering the locks
			// obtained earlier in the process worthless, so chunkize it, 500 at a time, slowly
			for (int start = 0; start < pendingTrips.size(); start += REHYDRATE_CHUNK) {
				int end = Math.min(start + REHYDRATE_CHUNK, pendingTrips.size());
				this.rehydrate(pendingTrips.subList(start, end), foundViews, nonexistentTrips);
			}
			pendingTrips.removeAll(foundViews.keySet());
			pendingTrips.removeAll(nonexistentTrips); // do not try to repeatedly find junk
			if (pendingTrips.isEmpty()) {
				break;
			}
			// if we're still owing the user some, just SPIN THE SHIT (not really, its a sleep) out of the cpu
			// because if those are being built already by other callers, chances are, they will land here
			// eventually..., otherwise throw it at the user
			if (System.currentTimeMillis() >= giveupTimestamp) {
				throw ServiceException.failed(ServiceFailure.UNAVAILABLE, "Trip data is being rebuilt, try again");
			}
			this.sleepPoll();
		} while (true);
		
		List<TripPublicView> orderedViews = new ArrayList<>();
		for (long tripId : uniqueTrips) { // do NOT resend duplicates
			TripPublicView view = foundViews.get(tripId);
			if (view != null) {
				orderedViews.add(view);
			}
		}
		return orderedViews;
	}
	
	// leases every trip it can (already leased ones are skipped), rebuilds them all in one db query,
	private int rehydrate(List<Long> tripIds, Map<Long, TripPublicView> outBuiltViews, Set<Long> outNonexistentTrips) {
		Map<Long, RedisLease> heldLeases = new HashMap<>();
		try {
			// only build what we can touch (we leased it, nobody else was touching them)
			// this will acquire the lease to every trip (could be none though)
			rehydrateLeases.acquireAShitloadOfLeasesNow(heldLeases, tripIds);
			List<Long> leasedTrips = new ArrayList<>(heldLeases.keySet());
			// we can touch nobody, they're being rebuilt already, return early
			if (leasedTrips.isEmpty()) {
				return 0;
			}
			int rehydratedViews = 0;
			Set<Long> existingTrips = new HashSet<>();
			// rebuild and cache each one of them into redis in a batch
			// also return it locally via a PBP map too so we can append it 
			// instead of doing another redis round trip
			List<TripPublicView> freshFromDb = database.getMany(leasedTrips); // fetch this fresh from the database
			if (freshFromDb.size() != 0) {
				// the db may stall or just be slow, this will attempt to renew all leases
				// if one lease cant be renewed, it is mapped to false 
				Map<String, Boolean> renewalResult = rehydrateLeases.renewAShitloadOfLeases(heldLeases.values());
				// find out what is eligible for rehydration (we still own the lease)
				List<Map.Entry<String, TripPublicView>> toCacheInRedis = new ArrayList<>();
				for (TripPublicView view : freshFromDb) {
					existingTrips.add(view.trip().id());
					String tripKey = String.valueOf(view.trip().id());
					if (!renewalResult.get(tripKey)) {
						continue; // lost the lease, thank you postgres, gg
					}
					toCacheInRedis.add(Map.entry(tripKey, view));
					outBuiltViews.put(view.trip().id(), view);
					++rehydratedViews;
				}
				// put rehydrated entries into redis all at once, zoop
				cachedPublicViews.putAll(toCacheInRedis, this.viewTtl);
			}
			for (long tripId : leasedTrips) {
				// if user fetched for crap, return back crap, GIGO
				// (a view dropped for a lost lease still exists, it just goes back to polling)
				if (!existingTrips.contains(tripId)) {
					outNonexistentTrips.add(tripId);
				}
			}
			return rehydratedViews;
		} finally {
			// only our own leases: one that expired and got taken by someone else is not ours to drop
			rehydrateLeases.releaseAShitloadOfLeases(heldLeases.values());
		}
	}
	
	private void sleepPoll() {
		// defensive programming 101
		try {
			Thread.sleep(waitPollMs);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw ServiceException.failed(ServiceFailure.UNAVAILABLE, "Interrupted while waiting for trip data");
		}
	}
	
	private static List<String> toKeys(List<Long> tripIds) {
		List<String> keys = new ArrayList<>();
		for (Long tripId : tripIds) {
			keys.add(String.valueOf(tripId));
		}
		return keys;
	}
}
