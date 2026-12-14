package dev.busbooking.impl.security;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Base64;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

class HmacWebhookSignaturesTest {

	private static final byte[] SECRET_BYTES = filledBytes(32, (byte) 0x3C);
	private static final byte[] OTHER_SECRET_BYTES = filledBytes(32, (byte) 0x4D);
	private static final String SECRET_B64 = Base64.getEncoder().encodeToString(SECRET_BYTES);

	@Test
	void rejectsShortOrInvalidSecret() {
		String shortSecret = Base64.getEncoder().encodeToString(filledBytes(31, (byte) 0x01));

		assertThrows(IllegalStateException.class, () -> new HmacWebhookSignatures(shortSecret));
		assertThrows(IllegalStateException.class, () -> new HmacWebhookSignatures("not-base64!!!"));
	}

	@Test
	void verifiesValidSignatureAndTrimsSignatureWhitespace() throws Exception {
		HmacWebhookSignatures verifier = new HmacWebhookSignatures(SECRET_B64);
		byte[] body = "{\"txnId\":\"TXN-1\",\"outcome\":\"APPROVED\"}".getBytes(StandardCharsets.UTF_8);
		String signature = sign(SECRET_BYTES, body);

		assertTrue(verifier.verify(body, signature));
		assertTrue(verifier.verify(body, "  " + signature + "\n"));
	}

	@Test
	void verifiesEmptyBodyWithValidSignature() throws Exception {
		HmacWebhookSignatures verifier = new HmacWebhookSignatures(SECRET_B64);
		byte[] empty = new byte[0];

		assertTrue(verifier.verify(empty, sign(SECRET_BYTES, empty)));
	}

	@Test
	void rejectsWrongSignatureAndSingleByteBodyModification() throws Exception {
		HmacWebhookSignatures verifier = new HmacWebhookSignatures(SECRET_B64);
		byte[] body = "{\"txnId\":\"TXN-1\",\"outcome\":\"APPROVED\"}".getBytes(StandardCharsets.UTF_8);
		String validSig = sign(SECRET_BYTES, body);
		String wrongSecretSig = sign(OTHER_SECRET_BYTES, body);

		byte[] modified = body.clone();
		modified[modified.length - 1] ^= 0x01;

		assertFalse(verifier.verify(body, wrongSecretSig));
		assertFalse(verifier.verify(modified, validSig));
	}

	@Test
	void rejectsNullBody() throws Exception {
		HmacWebhookSignatures verifier = new HmacWebhookSignatures(SECRET_B64);
		String signature = sign(SECRET_BYTES, new byte[0]);

		assertFalse(verifier.verify(null, signature));
	}

	@ParameterizedTest
	@NullAndEmptySource
	@ValueSource(strings = { "   ", "!!!not-base64!!!" })
	void rejectsNullBlankOrMalformedSignature(String signature) {
		HmacWebhookSignatures verifier = new HmacWebhookSignatures(SECRET_B64);
		byte[] body = "payload".getBytes(StandardCharsets.UTF_8);

		assertFalse(verifier.verify(body, signature));
	}

	private static byte[] filledBytes(int length, byte value) {
		byte[] bytes = new byte[length];
		Arrays.fill(bytes, value);
		return bytes;
	}

	private static String sign(byte[] key, byte[] body) throws Exception {
		Mac mac = Mac.getInstance("HmacSHA256");
		mac.init(new SecretKeySpec(key, "HmacSHA256"));
		return Base64.getEncoder().encodeToString(mac.doFinal(body));
	}
}
