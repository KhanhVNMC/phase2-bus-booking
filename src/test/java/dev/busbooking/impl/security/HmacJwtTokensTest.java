package dev.busbooking.impl.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Base64;
import java.util.Optional;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import dev.busbooking.domain.consts.UserRole;
import dev.busbooking.domain.security.IAccessTokens.AccessClaims;

class HmacJwtTokensTest {

	private static final byte[] SECRET_BYTES = filledBytes(32, (byte) 0x2A);
	private static final byte[] OTHER_SECRET_BYTES = filledBytes(32, (byte) 0x5B);
	private static final String SECRET_B64 = Base64.getEncoder().encodeToString(SECRET_BYTES);
	private static final String OTHER_SECRET_B64 = Base64.getEncoder().encodeToString(OTHER_SECRET_BYTES);
	private static final String HEADER_B64 = base64Url("{\"alg\":\"HS256\",\"typ\":\"JWT\"}");

	@ParameterizedTest
	@NullAndEmptySource
	@ValueSource(strings = { "   ", "not-valid-base64!!!" })
	void decodeKeyRejectsNullBlankOrMalformedBase64(String secret) {
		assertThrows(IllegalStateException.class, () -> HmacJwtTokens.decodeKey(secret, "JWT_SECRET"));
	}

	@Test
	void decodeKeyRequiresAtLeast32Bytes() {
		String shortKey = Base64.getEncoder().encodeToString(filledBytes(31, (byte) 1));
		assertThrows(IllegalStateException.class, () -> HmacJwtTokens.decodeKey(shortKey, "JWT_SECRET"));
		assertEquals(32, HmacJwtTokens.decodeKey("  " + SECRET_B64 + "  ", "JWT_SECRET").length);
	}

	@Test
	void issuesAndVerifiesValidToken() {
		HmacJwtTokens tokens = new HmacJwtTokens(SECRET_B64, "busbooking", 3600);
		assertEquals(3600, tokens.ttlSeconds());

		String jwt = tokens.issue(123456789L, UserRole.ADMIN);
		Optional<AccessClaims> claims = tokens.verify(jwt);

		assertTrue(claims.isPresent());
		assertEquals(123456789L, claims.get().userId());
		assertEquals(UserRole.ADMIN, claims.get().role());
		assertEquals(3600, claims.get().expiresAt() - claims.get().issuedAt());
	}

	@ParameterizedTest
	@NullAndEmptySource
	@ValueSource(strings = { "   ", "singlepart", "a.b", "a.b.c.d", "wrongheader.e30.sig" })
	void returnsEmptyForNullOrMalformedToken(String token) {
		HmacJwtTokens tokens = new HmacJwtTokens(SECRET_B64, "busbooking", 3600);
		assertTrue(tokens.verify(token).isEmpty());
	}

	@Test
	void returnsEmptyWhenTokenExceedsMaxLength() {
		HmacJwtTokens tokens = new HmacJwtTokens(SECRET_B64, "busbooking", 3600);
		String oversized = HEADER_B64 + "." + "a".repeat(4096) + ".sig";

		assertTrue(tokens.verify(oversized).isEmpty());
	}

	@Test
	void returnsEmptyForWrongSignatureTamperedPayloadOrDifferentSecret() {
		HmacJwtTokens tokens = new HmacJwtTokens(SECRET_B64, "busbooking", 3600);
		HmacJwtTokens otherTokens = new HmacJwtTokens(OTHER_SECRET_B64, "busbooking", 3600);
		String jwt = tokens.issue(42L, UserRole.USER);
		String[] parts = jwt.split("\\.");

		char flipped = parts[2].charAt(0) == 'A' ? 'B' : 'A';
		String badSig = parts[0] + "." + parts[1] + "." + flipped + parts[2].substring(1);
		String tamperedPayload = parts[0] + "." + base64Url("{\"sub\":\"99\",\"role\":\"SUPER_ADMIN\"}") + "." + parts[2];

		assertTrue(tokens.verify(badSig).isEmpty());
		assertTrue(tokens.verify(tamperedPayload).isEmpty());
		assertTrue(otherTokens.verify(jwt).isEmpty());
	}

	@Test
	void returnsEmptyWhenIssuerDoesNotMatch() {
		HmacJwtTokens issuerA = new HmacJwtTokens(SECRET_B64, "service-a", 3600);
		HmacJwtTokens issuerB = new HmacJwtTokens(SECRET_B64, "service-b", 3600);

		assertTrue(issuerB.verify(issuerA.issue(10L, UserRole.USER)).isEmpty());
	}

	@Test
	void returnsEmptyWhenTokenExpired() throws Exception {
		HmacJwtTokens zeroTtl = new HmacJwtTokens(SECRET_B64, "busbooking", 0);
		assertTrue(zeroTtl.verify(zeroTtl.issue(10L, UserRole.USER)).isEmpty());

		HmacJwtTokens verifier = new HmacJwtTokens(SECRET_B64, "busbooking", 3600);
		long now = System.currentTimeMillis() / 1000;
		String expired = signedToken(HEADER_B64, payloadJson("10", "USER", "busbooking", now - 120, now - 10), SECRET_BYTES);

		assertTrue(verifier.verify(expired).isEmpty());
	}

	@Test
	void returnsEmptyWhenIssuedAtIsInFuture() throws Exception {
		HmacJwtTokens verifier = new HmacJwtTokens(SECRET_B64, "busbooking", 3600);
		long now = System.currentTimeMillis() / 1000;
		String futureToken = signedToken(HEADER_B64, payloadJson("10", "USER", "busbooking", now + 60, now + 3600), SECRET_BYTES);

		assertTrue(verifier.verify(futureToken).isEmpty());
	}

	@ParameterizedTest
	@ValueSource(strings = { "0", "-1", "012", "abc", "9223372036854775808" })
	void returnsEmptyForInvalidSubject(String subject) throws Exception {
		HmacJwtTokens verifier = new HmacJwtTokens(SECRET_B64, "busbooking", 3600);
		long now = System.currentTimeMillis() / 1000;
		String token = signedToken(HEADER_B64, payloadJson(subject, "USER", "busbooking", now - 5, now + 300), SECRET_BYTES);

		assertTrue(verifier.verify(token).isEmpty());
	}

	@Test
	void returnsEmptyForInvalidRoleOrWrongHeader() throws Exception {
		HmacJwtTokens verifier = new HmacJwtTokens(SECRET_B64, "busbooking", 3600);
		long now = System.currentTimeMillis() / 1000;

		String badRole = signedToken(HEADER_B64, payloadJson("10", "OWNER", "busbooking", now - 5, now + 300), SECRET_BYTES);
		String badHeader = signedToken(base64Url("{\"alg\":\"none\",\"typ\":\"JWT\"}"), payloadJson("10", "USER", "busbooking", now - 5, now + 300), SECRET_BYTES);

		assertTrue(verifier.verify(badRole).isEmpty());
		assertTrue(verifier.verify(badHeader).isEmpty());
	}

	private static byte[] filledBytes(int length, byte value) {
		byte[] bytes = new byte[length];
		Arrays.fill(bytes, value);
		return bytes;
	}

	private static String base64Url(String text) {
		return Base64.getUrlEncoder().withoutPadding().encodeToString(text.getBytes(StandardCharsets.UTF_8));
	}

	private static String payloadJson(String sub, String role, String iss, long iat, long exp) {
		return "{\"sub\":\"" + sub + "\",\"role\":\"" + role + "\",\"iss\":\"" + iss + "\",\"iat\":" + iat + ",\"exp\":" + exp + "}";
	}

	private static String signedToken(String encodedHeader, String payloadJson, byte[] secret) throws Exception {
		String signingInput = encodedHeader + "." + base64Url(payloadJson);
		Mac mac = Mac.getInstance("HmacSHA256");
		mac.init(new SecretKeySpec(secret, "HmacSHA256"));
		String sig = Base64.getUrlEncoder().withoutPadding().encodeToString(mac.doFinal(signingInput.getBytes(StandardCharsets.UTF_8)));
		return signingInput + "." + sig;
	}
}
