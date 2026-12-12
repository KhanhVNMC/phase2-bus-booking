package dev.busbooking.support;

import dev.busbooking.domain.security.IPasswordHasher;

public class FastPasswordHasher implements IPasswordHasher {
	private int hashCalls;
	private int matchesCalls;

	public int hashCalls() {
		return hashCalls;
	}

	public int matchesCalls() {
		return matchesCalls;
	}

	public void resetCounts() {
		hashCalls = 0;
		matchesCalls = 0;
	}

	@Override
	public String hash(String rawPassword) {
		hashCalls++;
		return "fast$" + rawPassword;
	}

	@Override
	public boolean matches(String rawPassword, String passwordHash) {
		matchesCalls++;
		return rawPassword != null && ("fast$" + rawPassword).equals(passwordHash);
	}
}
