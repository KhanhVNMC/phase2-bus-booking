package dev.busbooking.impl.toolkit;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.fasterxml.jackson.core.JsonProcessingException;

import dev.busbooking.utils.Sputnik;
import redis.clients.jedis.RedisClient;
import redis.clients.jedis.Response;
import redis.clients.jedis.params.ScanParams;
import redis.clients.jedis.params.SetParams;
import redis.clients.jedis.resps.ScanResult;
import redis.clients.jedis.util.CompareCondition;

/**
 * (C) 2026 gkvndev, All rights reserved.
 * Originally from Patchouli Engine (dev.gkvn.patchouli), the author's personal project.
 * Do not use, copy or redistribute outside of this project without permission.
 */
public final class RedisDict<V> {
	private static final int SCAN_BATCH_SIZE = 256;
	
	private final RedisClient redisClient;
	private final String prefix;
	private final Class<V> valueClass;
	
	/**
	 * Creates a typed Redis dictionary.
	 *
	 * @param redisClient the Redis client
	 * @param prefix the Redis key prefix
	 * @param valueClass the stored value type
	 */
	public RedisDict(RedisClient redisClient, String prefix, Class<V> valueClass) {
		this.redisClient = redisClient;
		this.prefix = prefix;
		this.valueClass = valueClass;
	}
	
	/**
	 * Stores a value without expiration.
	 *
	 * @param key the dictionary key
	 * @param value the value to store
	 * @throws IllegalArgumentException if the key is null or serialization fails
	 */
	public void put(String key, V value) {
		this.client().set(this.toRedisKey(key), this.serialize(key, value));
	}
	
	/**
	 * Stores a value with expiration.
	 *
	 * @param key the dictionary key
	 * @param value the value to store
	 * @param duration the expiration duration
	 * @throws IllegalArgumentException if the key or duration is invalid, or serialization fails
	 */
	public void put(String key, V value, Duration duration) {
		this.client().set(
			this.toRedisKey(key), this.serialize(key, value),
			SetParams.setParams().px(this.toPositiveMs(duration))
		);
	}
	
	/**
	 * Stores a value only when the key does not exist.
	 *
	 * @param key the dictionary key
	 * @param value the value to store
	 * @param duration the expiration duration
	 * @return {@code true} if the value was stored
	 */
	public boolean putIfAbsent(String key, V value, Duration duration) {
		String response = this.client().set(
			this.toRedisKey(key), this.serialize(key, value),
			SetParams.setParams().nx().px(this.toPositiveMs(duration))
		);
		return "OK".equals(response);
	}
	
	/**
	 * Renews a value's expiration if its current value matches the expected value.
	 *
	 * @param key the dictionary key
	 * @param expected the expected current value
	 * @param duration the new expiration duration
	 * @return {@code true} if the expiration was renewed
	 */
	public boolean renewIfEquals(String key, V expected, Duration duration) {
		String expectedJson = this.serialize(key, expected);
		String response = this.client().set(
			this.toRedisKey(key), expectedJson,
			SetParams.setParams()
				.condition(CompareCondition.valueEq(expectedJson))
			.px(this.toPositiveMs(duration))
		);
		return "OK".equals(response);
	}
	
	/**
	 * Replaces a value only when its current value matches the expected value.
	 *
	 * @param key the dictionary key
	 * @param expected the expected current value
	 * @param value the replacement value
	 * @param duration the new expiration duration
	 * @return {@code true} if the value was replaced
	 */
	public boolean replaceIfEquals(String key, V expected, V value, Duration duration) {
		String expectedJson = this.serialize(key, expected);
		String response = this.client().set(
			this.toRedisKey(key), this.serialize(key, value),
			SetParams.setParams()
				.condition(CompareCondition.valueEq(expectedJson))
			.px(this.toPositiveMs(duration))
		);
		return "OK".equals(response);
	}
	
	/**
	 * Gets a stored value.
	 *
	 * @param key the dictionary key
	 * @return the stored value, or {@code null} if absent
	 * @throws IllegalStateException if deserialization fails
	 */
	public V get(String key) {
		return this.deserialize(key, this.client().get(this.toRedisKey(key)));
	}
	
	/**
	 * Gets many stored values in one round trip (MGET).
	 *
	 * @param keys the dictionary keys
	 * @return the values in the same order as the keys, {@code null} where absent
	 * @throws IllegalStateException if deserialization fails
	 */
	public List<V> getAll(List<String> keys) {
		List<V> values = new ArrayList<>();
		if (keys.isEmpty()) {
			return values;
		}
		String[] redisKeys = new String[keys.size()];
		for (int i = 0; i < keys.size(); ++i) {
			redisKeys[i] = this.toRedisKey(keys.get(i));
		}
		List<String> jsons = this.client().mget(redisKeys);
		for (int i = 0; i < keys.size(); ++i) {
			values.add(this.deserialize(keys.get(i), jsons.get(i)));
		}
		return values;
	}
	
	/**
	 * Removes many keys in one round trip (DEL).
	 *
	 * @param keys the dictionary keys
	 * @return how many keys existed and were removed
	 */
	public long removeAll(List<String> keys) {
		if (keys.isEmpty()) {
			return 0;
		}
		String[] redisKeys = new String[keys.size()];
		for (int i = 0; i < keys.size(); ++i) {
			redisKeys[i] = this.toRedisKey(keys.get(i));
		}
		return this.client().del(redisKeys);
	}
	
	// batched versions of the equivalents
	public void putAll(Collection<Map.Entry<String, V>> entries, Duration duration) {
		if (entries == null || entries.isEmpty()) {
			return;
		}
		SetParams params = SetParams.setParams().px(this.toPositiveMs(duration));
		try (var pipeline = this.client().pipelined()) {
			for (Map.Entry<String, V> entry : entries) {
				String key = entry.getKey();
				pipeline.set(
					this.toRedisKey(key),
					this.serialize(key, entry.getValue()),
					params
				);
			}
			pipeline.sync(); // this blocks
		} // this dispatches the entire thing in 1 net round trip
	}
	
	public Map<String, Boolean> putBatchedIfAbsent(Collection<Map.Entry<String, V>> entries, Duration duration) {
		if (entries == null || entries.isEmpty()) {
			return Collections.emptyMap();
		}
		SetParams params = SetParams.setParams().nx().px(this.toPositiveMs(duration)); // same as the one above
		Map<String, Response<String>> responses = new LinkedHashMap<>(entries.size());
		try (var pipeline = this.client().pipelined()) {
			for (Map.Entry<String, V> entry : entries) {
				String key = entry.getKey();
				V value = entry.getValue();
				responses.put(key, pipeline.set(
					this.toRedisKey(key), 
					this.serialize(key, value), params
				));
			}
			pipeline.sync(); // this blocks
		} // this dispatches the entire thing in 1 net round trip
		Map<String, Boolean> results = new LinkedHashMap<>(entries.size());
		for (var entry : responses.entrySet()) {
			results.put(entry.getKey(), "OK".equals(entry.getValue().get()));
		}
		return results;
	}
	
	public Map<String, Boolean> removeBatchedIfEquals(Collection<Map.Entry<String, V>> entries) {
		if (entries == null || entries.isEmpty()) {
			return Collections.emptyMap();
		}
		Map<String, Response<Long>> responses = new LinkedHashMap<>(entries.size());
		try (var pipeline = this.client().pipelined()) {
			for (Map.Entry<String, V> entry : entries) {
				String key = entry.getKey();
				String expectedJson = this.serialize(key, entry.getValue());
				responses.put(key, pipeline.delex(
					this.toRedisKey(key), 
					CompareCondition.valueEq(expectedJson)
				));
			}
			pipeline.sync(); // this blocks
		} // this dispatches the entire thing in 1 net round trip
		Map<String, Boolean> results = new LinkedHashMap<>(entries.size());
		for (Map.Entry<String, Response<Long>> entry : responses.entrySet()) {
			results.put(entry.getKey(), Long.valueOf(1L).equals(entry.getValue().get()));
		}
		return results;
	}
	
	public Map<String, Boolean> renewBatchedIfEquals(Collection<Map.Entry<String, V>> entries, Duration duration) {
		if (entries == null || entries.isEmpty()) {
			return Collections.emptyMap();
		}
		long ttlMs = this.toPositiveMs(duration);
		Map<String, Response<String>> responses = new LinkedHashMap<>(entries.size());
		try (var pipeline = this.client().pipelined()) {
			for (Map.Entry<String, V> entry : entries) {
				String key = entry.getKey();
				String expectedJson = this.serialize(key, entry.getValue());
				responses.put(key, pipeline.set(
					this.toRedisKey(key), expectedJson, SetParams.setParams()
					.condition(CompareCondition.valueEq(expectedJson))
					.px(ttlMs)
				));
			}
			pipeline.sync(); // this blocks
		} // this dispatches the entire thing in 1 net round trip
		Map<String, Boolean> results = new LinkedHashMap<>(entries.size());
		for (Map.Entry<String, Response<String>> entry : responses.entrySet()) {
			results.put(entry.getKey(), "OK".equals(entry.getValue().get()));
		}
		return results;
	}
	
	/**
	 * Checks whether a key exists.
	 *
	 * @param key the dictionary key
	 * @return {@code true} if the key exists
	 */
	public boolean containsKey(String key) {
		return this.client().exists(this.toRedisKey(key));
	}
	
	/**
	 * Removes and returns a stored value.
	 *
	 * @param key the dictionary key
	 * @return the removed value, or {@code null} if absent
	 * @throws IllegalStateException if deserialization fails
	 */
	public V remove(String key) {
		return this.deserialize(key, this.client().getDel(this.toRedisKey(key)));
	}
	
	/**
	 * Removes a value only when its current value matches the expected value.
	 *
	 * @param key the dictionary key
	 * @param expected the expected current value
	 * @return {@code true} if the value was removed
	 */
	public boolean removeIfEquals(String key, V expected) {
		String expectedJson = this.serialize(key, expected);
		return this.client().delex(
			this.toRedisKey(key),
			CompareCondition.valueEq(expectedJson)
		) == 1L;
	}
	
	/**
	 * Sets a key's expiration.
	 *
	 * @param key the dictionary key
	 * @param duration the expiration duration
	 * @return {@code true} if the expiration was set
	 */
	public boolean expire(String key, Duration duration) {
		return this.client().pexpire(this.toRedisKey(key), this.toPositiveMs(duration)) == 1L;
	}
	
	/**
	 * Gets a key's remaining lifetime in seconds.
	 *
	 * @param key the dictionary key
	 * @return the remaining seconds, {@code -1} without expiration, or {@code -2} if absent
	 */
	public long getTTL(String key) {
		return this.client().ttl(this.toRedisKey(key));
	}
	
	/**
	 * Gets all matching Redis keys, including their prefix.
	 *
	 * @return the matching Redis keys
	 */
	public Set<String> keySet() {
		Set<String> keys = new HashSet<>();
		ScanParams params = new ScanParams().match(prefix + ":*").count(SCAN_BATCH_SIZE);
		String cursor = ScanParams.SCAN_POINTER_START;
		do {
			ScanResult<String> result = this.client().scan(cursor, params);
			keys.addAll(result.getResult());
			cursor = result.getCursor();
		} while (!ScanParams.SCAN_POINTER_START.equals(cursor));
		return keys;
	}
	
	/**
	 * Counts all matching keys.
	 *
	 * @return the number of matching keys
	 */
	public int count() {
		return this.keySet().size();
	}
	
	private String toRedisKey(String key) {
		if (key == null) {
			throw new IllegalArgumentException("key is null");
		}
		return prefix + ":" + key;
	}
	
	private RedisClient client() {
		return this.redisClient;
	}
	
	private String serialize(String key, V value) {
		try {
			return Sputnik.getObjectMapper().writeValueAsString(value);
		} catch (JsonProcessingException e) {
			throw new IllegalArgumentException("Could not serialize Redis value for key: " + key, e);
		}
	}
	
	private V deserialize(String key, String json) {
		if (json == null) {
			return null;
		}
		try {
			return Sputnik.getObjectMapper().readValue(json, valueClass);
		} catch (JsonProcessingException e) {
			throw new IllegalStateException("Could not deserialize Redis value for key: " + key, e);
		}
	}
	
	private long toPositiveMs(Duration duration) {
		if (duration == null || duration.isNegative() || duration.isZero()) {
			throw new IllegalArgumentException("Expiration duration must be positive");
		}
		return duration.toMillis();
	}
}