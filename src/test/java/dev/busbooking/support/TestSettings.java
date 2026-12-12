package dev.busbooking.support;

import dev.busbooking.domain.settings.IAuthSettings;

public class TestSettings implements IAuthSettings {
	public int verificationCodeTtlSeconds = 600;
	public int verificationMaxAttempts = 5;
	public int verificationResendCooldownSeconds = 60;

	@Override
	public int getVerificationCodeTtlSeconds() {
		return verificationCodeTtlSeconds;
	}

	@Override
	public int getVerificationMaxAttempts() {
		return verificationMaxAttempts;
	}

	@Override
	public int getVerificationResendCooldownSeconds() {
		return verificationResendCooldownSeconds;
	}
}
