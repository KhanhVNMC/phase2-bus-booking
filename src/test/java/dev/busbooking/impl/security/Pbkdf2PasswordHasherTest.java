package dev.busbooking.impl.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

class Pbkdf2PasswordHasherTest {

	@Test
	void hashProducesUniqueSaltPerInvocationAndMatchesExpectedFormat() {
		Pbkdf2PasswordHasher hasher = new Pbkdf2PasswordHasher(1_000);

		String first = hasher.hash("Passw0rd!");
		String second = hasher.hash("Passw0rd!");

		assertNotEquals(first, second);
		String[] parts = first.split("\\$", -1);
		assertEquals(4, parts.length);
		assertEquals("pbkdf2", parts[0]);
		assertEquals("1000", parts[1]);
	}

	@Test
	void matchesValidatesCorrectAndIncorrectPasswords() {
		Pbkdf2PasswordHasher hasher = new Pbkdf2PasswordHasher(1_000);
		String stored = hasher.hash("SecretPass123!");

		assertTrue(hasher.matches("SecretPass123!", stored));
		assertFalse(hasher.matches("secretpass123!", stored));
		assertFalse(hasher.matches("SecretPass123! ", stored));
		assertFalse(hasher.matches("wrong", stored));
		assertFalse(hasher.matches(null, stored));
	}

	@Test
	void matchesUsesStoredIterationsFromHashString() {
		Pbkdf2PasswordHasher legacyHasher = new Pbkdf2PasswordHasher(500);
		Pbkdf2PasswordHasher upgradedHasher = new Pbkdf2PasswordHasher(2_000);

		String legacyHash = legacyHasher.hash("UpgradeSafe99!");

		assertTrue(upgradedHasher.matches("UpgradeSafe99!", legacyHash));
		assertFalse(upgradedHasher.matches("WrongPass", legacyHash));
	}

	@ParameterizedTest
	@NullAndEmptySource
	@ValueSource(strings = {
		"pbkdf2$1000$onlythree",
		"bcrypt$1000$c2FsdA==$aGFzaA==",
		"pbkdf2$notanint$c2FsdA==$aGFzaA==",
		"pbkdf2$0$c2FsdA==$aGFzaA==",
		"pbkdf2$-10$c2FsdA==$aGFzaA==",
		"pbkdf2$1000$!!!$aGFzaA==",
		"pbkdf2$1000$c2FsdA==$!!!",
		"pbkdf2$1000$$aGFzaA=="
	})
	void matchesRejectsNullOrMalformedHashes(String hash) {
		Pbkdf2PasswordHasher hasher = new Pbkdf2PasswordHasher(1_000);

		assertFalse(hasher.matches("SecretPass123!", hash));
	}
}
