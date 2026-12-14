package dev.busbooking.support;

import dev.busbooking.domain.security.IVerificationCodes;

public class StubVerificationCodes implements IVerificationCodes {
	private String nextCode = "123456";

	public void setNextCode(String nextCode) {
		this.nextCode = nextCode;
	}

	@Override
	public String generate() {
		return nextCode;
	}

	@Override
	public String digest(String email, String code) {
		return "digest:" + email + ":" + code;
	}
}
