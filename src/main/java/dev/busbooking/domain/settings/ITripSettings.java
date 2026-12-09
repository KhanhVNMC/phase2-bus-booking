package dev.busbooking.domain.settings;

// what the trip service needs from the config, the composition root implements it
public interface ITripSettings {
	int getDefaultBookingCutoffMinutes();
	int getMinBookingCutoffMinutes();
	int getMinSellableSeats();
	int getTripCompletionBufferMinutes();
}
