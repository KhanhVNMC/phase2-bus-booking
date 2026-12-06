package dev.busbooking.domain.settings;

// what the auth service needs from the config, the composition root implements it
public interface IAuthSettings {
	int getVerificationCodeTtlSeconds();
	int getVerificationMaxAttempts();
	int getVerificationResendCooldownSeconds();
}
