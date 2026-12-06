package dev.janitor.busbooking.impl.ephemeral;

import java.time.Duration;
import java.util.Optional;

import dev.janitor.busbooking.impl.toolkit.RedisCounter;
import dev.janitor.busbooking.impl.toolkit.RedisDict;
import dev.janitor.busbooking.model.PendingEmailVerification;
import dev.janitor.busbooking.repository.IPendingVerificationStore;
import redis.clients.jedis.RedisClient;

public class RedisPendingVerificationStore implements IPendingVerificationStore {
	private static final String PENDING_PREFIX = "janitor:verify:pending";
	private static final String ATTEMPTS_PREFIX = "janitor:verify:attempts";
	private static final String COOLDOWN_PREFIX = "janitor:verify:cooldown";
	
	private final RedisDict<PendingEmailVerification> pendingVerifications;
	private final RedisCounter failedAttempts;
	private final RedisDict<Boolean> resendCooldowns;
	
	public RedisPendingVerificationStore(RedisClient redisClient) {
		this.pendingVerifications = new RedisDict<>(redisClient, PENDING_PREFIX, PendingEmailVerification.class);
		this.failedAttempts = new RedisCounter(redisClient, ATTEMPTS_PREFIX);
		this.resendCooldowns = new RedisDict<>(redisClient, COOLDOWN_PREFIX, Boolean.class);
	}
	
	@Override
	public void put(String email, PendingEmailVerification pendingVerification, long ttlMs) {
		failedAttempts.clear(email);
		pendingVerifications.put(email, pendingVerification, Duration.ofMillis(ttlMs));
	}
	
	@Override
	public Optional<PendingEmailVerification> get(String email) {
		PendingEmailVerification pendingVerification = pendingVerifications.get(email);
		return pendingVerification == null ? Optional.empty() : Optional.of(pendingVerification);
	}
	
	@Override
	public void delete(String email) {
		pendingVerifications.remove(email);
		failedAttempts.clear(email);
	}
	
	@Override
	public long recordFailedAttempt(String email, long ttlMs) {
		return failedAttempts.increment(email, Duration.ofMillis(ttlMs));
	}
	
	@Override
	public boolean tryStartResendCooldown(String email, long cooldownMs) {
		return resendCooldowns.putIfAbsent(email, true, Duration.ofMillis(cooldownMs));
	}
}
