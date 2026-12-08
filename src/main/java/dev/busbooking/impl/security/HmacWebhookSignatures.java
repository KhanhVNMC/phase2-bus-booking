package dev.busbooking.impl.security;

import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.Base64;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import dev.busbooking.domain.security.IWebhookSignatures;

// X-Gateway-Signature = base64(HMAC-SHA256(PSP_WEBHOOK_SECRET, raw body))
public class HmacWebhookSignatures implements IWebhookSignatures {
	private static final String HMAC_ALGORITHM = "HmacSHA256";
	
	private final SecretKeySpec signingKey;
	
	public HmacWebhookSignatures(String base64Secret) {
		this.signingKey = new SecretKeySpec(HmacJwtTokens.decodeKey(base64Secret, "PSP_WEBHOOK_SECRET"), HMAC_ALGORITHM);
	}
	
	@Override
	public boolean verify(byte body[], String signature) {
		if (body == null || signature == null || signature.isBlank()) {
			return false;
		}
		byte given[];
		try {
			given = Base64.getDecoder().decode(signature.trim());
		} catch (IllegalArgumentException e) {
			return false;
		}
		return MessageDigest.isEqual(this.sign(body), given); // O(1) time, prevent timing leak
	}
	
	private byte[] sign(byte[] body) {
		try {
			Mac mac = Mac.getInstance(HMAC_ALGORITHM);
			mac.init(this.signingKey);
			return mac.doFinal(body);
		} catch (GeneralSecurityException e) {
			throw new IllegalStateException("HmacSHA256 is not available on this JVM", e);
		}
	}
}
