package dev.busbooking.impl.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.Base64;

import org.junit.jupiter.api.Test;

class HmacVerificationCodesTest {

	private static final String SECRET_A = base64Key(32, (byte) 0x11);
	private static final String SECRET_B = base64Key(32, (byte) 0x22);

	@Test
	void rejectsShortOrInvalidSecret() {
		String shortSecret = base64Key(31, (byte) 0x11);

		assertThrows(IllegalStateException.class, () -> new HmacVerificationCodes(shortSecret));
		assertThrows(IllegalStateException.class, () -> new HmacVerificationCodes("invalid!!!base64"));
	}

	@Test
	void generateAlwaysProducesSixDigits() {
		HmacVerificationCodes codes = new HmacVerificationCodes(SECRET_A);

		for (int i = 0; i < 200; i++) {
			String code = codes.generate();
			assertTrue(code.matches("[0-9]{6}"));
		}
	}

	@Test
	void digestIsDeterministicAndBoundToEmailAndSecret() {
		HmacVerificationCodes codesA = new HmacVerificationCodes(SECRET_A);
		HmacVerificationCodes codesB = new HmacVerificationCodes(SECRET_B);

		String first = codesA.digest("alice@example.com", "123456");
		String second = codesA.digest("alice@example.com", "123456");
		String otherEmail = codesA.digest("bob@example.com", "123456");
		String otherCode = codesA.digest("alice@example.com", "654321");
		String otherSecret = codesB.digest("alice@example.com", "123456");

		assertEquals(first, second);
		assertNotEquals(first, otherEmail);
		assertNotEquals(first, otherCode);
		assertNotEquals(first, otherSecret);
	}

	private static String base64Key(int length, byte fill) {
		byte[] bytes = new byte[length];
		Arrays.fill(bytes, fill);
		return Base64.getEncoder().encodeToString(bytes);
	}
}
