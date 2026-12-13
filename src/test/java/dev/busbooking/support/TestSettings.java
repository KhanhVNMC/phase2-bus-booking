package dev.busbooking.support;

import dev.busbooking.domain.settings.IApiSettings;
import dev.busbooking.domain.settings.IAuthSettings;
import dev.busbooking.domain.settings.IBookingSettings;
import dev.busbooking.domain.settings.ITripSettings;

public class TestSettings implements IApiSettings, IAuthSettings, ITripSettings, IBookingSettings {
	public boolean apiV1Enabled = true;
	public boolean instantPayPathEnabled = true;

	public int verificationCodeTtlSeconds = 600;
	public int verificationMaxAttempts = 5;
	public int verificationResendCooldownSeconds = 60;

	public int defaultBookingCutoffMinutes = 15;
	public int minBookingCutoffMinutes = 10;
	public int minSellableSeats = 1;
	public int tripCompletionBufferMinutes = 60;

	public int maxSeatsPerBooking = 6;
	public int paymentHoldTtlSeconds = 900;
	public int pspIntentTtlSeconds = 600;
	public int holdSweepIntervalSeconds = 30;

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

	@Override
	public int getDefaultBookingCutoffMinutes() {
		return defaultBookingCutoffMinutes;
	}

	@Override
	public int getMinBookingCutoffMinutes() {
		return minBookingCutoffMinutes;
	}

	@Override
	public int getMinSellableSeats() {
		return minSellableSeats;
	}

	@Override
	public int getTripCompletionBufferMinutes() {
		return tripCompletionBufferMinutes;
	}

	@Override
	public int getMaxSeatsPerBooking() {
		return maxSeatsPerBooking;
	}

	@Override
	public int getPaymentHoldTtlSeconds() {
		return paymentHoldTtlSeconds;
	}

	@Override
	public int getPspIntentTtlSeconds() {
		return pspIntentTtlSeconds;
	}

	@Override
	public int getHoldSweepIntervalSeconds() {
		return holdSweepIntervalSeconds;
	}

	@Override
	public boolean isApiV1Enabled() {
		return apiV1Enabled;
	}

	@Override
	public boolean isInstantPayPathEnabled() {
		return instantPayPathEnabled;
	}
}
