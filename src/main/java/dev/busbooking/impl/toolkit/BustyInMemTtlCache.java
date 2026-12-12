package dev.busbooking.impl.toolkit;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * (C) 2026 gkvndev, All rights reserved.
 * Originally from SkySim Scarlet (sbs.skysim.core.utils), the author's personal project.
 * Do not use, copy or redistribute outside of this project without permission.
 */
public class BustyInMemTtlCache<K, V> { // thread safe, i guess
	private final AtomicLong nextSweep;
	private final long pnsSweepDelayMs;
	
	public BustyInMemTtlCache(long pnsSweepDelayMs) {
		this.pnsSweepDelayMs = pnsSweepDelayMs;
		this.nextSweep = new AtomicLong(System.currentTimeMillis() + pnsSweepDelayMs);
	}
	
	private record TimedObject<V>(V value, long expiresAt) {
		static <V> TimedObject<V> of(V value, long ttl) {
			long now = System.currentTimeMillis();
			long expiresAt = ttl > Long.MAX_VALUE - now ? Long.MAX_VALUE : now + ttl; // cap to prevent into the past
			return new TimedObject<>(value, expiresAt);
		}
		
		boolean isExpired() {
			return System.currentTimeMillis() > expiresAt;
		}
	}
	
	private final Map<K, TimedObject<V>> handle = new ConcurrentHashMap<>();
	
	// get, null if none or expired
	public V get(K key) {
		TimedObject<V> entry = handle.get(key);
		if (entry == null) {
			return null;
		}
		if (entry.isExpired()) {
			this.handle.remove(key, entry); // only if not replaced by another thread meanwhile
			return null;
		}
		return entry.value();
	}
	
	// put with a TTL
	public V put(K key, V value, long ttl) {
		this.handle.put(key, TimedObject.of(value, ttl));
		this.sweepOpportunistically();
		return value;
	}
	
	@Deprecated
	public V getOrPutDefault(K key, V value, long ttl) {
		return handle.compute(key, (_, old) -> 
			old == null || old.isExpired() ? TimedObject.of(value, ttl) : old
		).value();
	}
	
	private void sweepOpportunistically() {
		long now = System.currentTimeMillis();
		long due = nextSweep.get();
		// spiritually: cmpxchg %src, dst
		if (now >= due && nextSweep.compareAndSet(due, now + this.pnsSweepDelayMs)) {
			handle.values().removeIf(TimedObject::isExpired);
		}
	}
}