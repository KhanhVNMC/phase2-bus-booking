package dev.busbooking.support;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import dev.busbooking.domain.entities.PendingEmailVerification;
import dev.busbooking.domain.repos.ephemeral.IPendingVerificationRepository;

public class InMemoryPendingVerificationRepository implements IPendingVerificationRepository {
	private final Map<String, PendingEmailVerification> pending = new HashMap<>();
	private final Map<String, Long> attempts = new HashMap<>();
	private final Set<String> cooldowns = new HashSet<>();
	private int putCount;
	private int deleteCount;

	public boolean hasPending(String email) {
		return pending.containsKey(email);
	}

	public long attemptCount(String email) {
		return attempts.getOrDefault(email, 0L);
	}

	public void clearCooldown(String email) {
		cooldowns.remove(email);
	}

	public int putCount() {
		return putCount;
	}

	public int deleteCount() {
		return deleteCount;
	}

	@Override
	public void put(String email, PendingEmailVerification pendingVerification, long ttlMs) {
		putCount++;
		attempts.remove(email);
		pending.put(email, pendingVerification);
	}

	@Override
	public Optional<PendingEmailVerification> get(String email) {
		return Optional.ofNullable(pending.get(email));
	}

	@Override
	public void delete(String email) {
		deleteCount++;
		pending.remove(email);
		attempts.remove(email);
	}

	@Override
	public long recordFailedAttempt(String email, long ttlMs) {
		return attempts.merge(email, 1L, Long::sum);
	}

	@Override
	public boolean tryStartResendCooldown(String email, long cooldownMs) {
		return cooldowns.add(email);
	}
}
