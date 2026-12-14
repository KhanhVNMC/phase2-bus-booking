package dev.busbooking.domain.services;

import java.util.List;

import org.jetbrains.annotations.Nullable;

import dev.busbooking.domain.consts.BookingStatus;
import dev.busbooking.domain.consts.PaymentOutcome;
import dev.busbooking.domain.entities.Booking;
import dev.busbooking.utils.QWordPtr;

public interface IBookingService {
	// a fresh hold plus the token the gateway pay page is opened with
	record PaymentHold(Booking booking, @Nullable String paymentUrl) {}
	
	// claims the seats as PAYMENT_HOLDING, paid later through the gateway. one hold per user
	// ASSIGNED_SEATING: seats (names) required, quantity ignored. OPEN_SEATING: quantity required, seats ignored
	// passengerName / passengerPhone null = the account holder's
	PaymentHold hold(long userId, long tripId, String passengerName, String passengerPhone, Integer quantity, List<String> seats);
	
	// for the instant path, no payment upstream at all
	PaymentHold holdWithoutPayment(long userId, long tripId, String passengerName, String passengerPhone, Integer quantity, List<String> seats);
	
	// the phase 1 one-shot: claims the seats as CONFIRMED right away, no hold, no payment
	// please dont do this... please ffs
	@Deprecated Booking bookLegacy(long userId, long tripId, String passengerName, String passengerPhone, Integer quantity, List<String> seats);
	
	// the gateway's (signed) verdict. APPROVED confirms; a late one abandons the hold and refunds
	// DECLINED / TIMED_OUT abandon the hold. safe to call twice
	void settlePayment(String txnId, PaymentOutcome outcome);
	
	// for the instant path, no payment at all
	Booking settleWithoutPayment(long bookingId, PaymentOutcome outcome);
	
	// owner or admin only
	Booking get(long userId, boolean admin, long bookingId);
	
	List<Booking> history(@Nullable QWordPtr totalBookings, long userId, Long pageIndex, Long pageSize);

	// null filters are ignored
	List<Booking> adminSearch(@Nullable QWordPtr totalBookings, Long userId, Long tripId, BookingStatus status, Long pageIndex, Long pageSize);
	
	// owner or admin, before the trip's booking cutoff only
	// a hold is abandoned (seats freed now), a paid booking is cancelled with a full refund
	Booking cancel(long userId, boolean admin, long bookingId);
	
	// the hold gc: abandons up to one batch of expired holds, returns how many
	int sweepExpiredHolds();
}
