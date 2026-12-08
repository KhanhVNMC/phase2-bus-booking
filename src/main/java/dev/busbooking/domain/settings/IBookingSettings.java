package dev.busbooking.domain.settings;

// what the booking service needs from the config, the composition root implements it
public interface IBookingSettings {
	int getMaxSeatsPerBooking();
	int getPaymentHoldTtlSeconds();
	int getPspIntentTtlSeconds();
	int getHoldSweepIntervalSeconds();
}
