package dev.busbooking.domain.repos.ephemeral;

import java.util.Optional;

// ttl bound payment tokens handed to the payment gateway, token -> booking id
// an expired token is just a late payment
public interface IPaymentTokenRepository {
	void put(String paymentToken, long bookingId, long ttlMs);
	
	Optional<Long> getBookingId(String paymentToken);
	
	void delete(String paymentToken);
}
