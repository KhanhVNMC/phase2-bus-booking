package dev.busbooking.support;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

import dev.busbooking.domain.consts.UserRole;
import dev.busbooking.domain.security.IAccessTokens;

public class StubAccessTokens implements IAccessTokens {
	private final Map<String, AccessClaims> tokens = new HashMap<>();
	private final long ttlSeconds;
	private int issueCalls;

	public StubAccessTokens() {
		this(3600L);
	}

	public StubAccessTokens(long ttlSeconds) {
		this.ttlSeconds = ttlSeconds;
	}

	public int issueCalls() {
		return issueCalls;
	}

	@Override
	public String issue(long userId, UserRole role) {
		issueCalls++;
		String token = "token-" + userId + "-" + role.name() + "-" + issueCalls;
		long now = System.currentTimeMillis() / 1000L;
		tokens.put(token, new AccessClaims(userId, role, now, now + ttlSeconds));
		return token;
	}

	@Override
	public long ttlSeconds() {
		return ttlSeconds;
	}

	@Override
	public Optional<AccessClaims> verify(String token) {
		if (token == null) {
			return Optional.empty();
		}
		return Optional.ofNullable(tokens.get(token));
	}
}
