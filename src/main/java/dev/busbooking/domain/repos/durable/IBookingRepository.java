package dev.busbooking.domain.repos.durable;

import java.util.List;
import java.util.Optional;
import java.util.function.BiConsumer;

import org.jetbrains.annotations.Nullable;

import dev.busbooking.domain.consts.BookingStatus;
import dev.busbooking.domain.consts.ReserveResult;
import dev.busbooking.domain.consts.SeatsType;
import dev.busbooking.domain.entities.Booking;
import dev.busbooking.utils.QWordPtr;

public interface IBookingRepository {
	Optional<Booking> get(long bookingId);

	List<Booking> listByUser(@Nullable QWordPtr totalBookings, long userId, Long pageIndex, Long pageSize);

	// null filters are ignored
	List<Booking> adminSearch(@Nullable QWordPtr totalBookings, Long userId, Long tripId, BookingStatus status, Long pageIndex, Long pageSize);
	
	// claims the seats on the trip and inserts the booking (PAYMENT_HOLDING), all or nothing
	// anything but RESERVED writes nothing
	ReserveResult reserve(Booking booking, SeatsType seatsType);
	
	// a hold is expired once now - paymentStartTime >= paymentExpiryMs
	// PAYMENT_HOLDING -> CONFIRMED (bookedAt = now), only if still holding and not expired
	boolean confirm(Object existingTx, long bookingId, long now, long paymentExpiryMs);
	
	default boolean confirm(long bookingId, long now, long paymentExpiryMs) {
		return this.confirm(null, bookingId, now, paymentExpiryMs);
	}
	
	// fromStatus -> toStatus (ABANDONED_PAYMENT | CANCELLED) and gives the seats back, all or nothing
	// CONFIRMED -> CANCELLED also executes the biconsumer (the Object in there is actually an EntityManager) callback (ignored otherwise)
	// false = the booking was not in fromStatus anymore (someone else got there first)
	boolean release(Object existingTx, long bookingId, BookingStatus fromStatus, BookingStatus toStatus, long invalidatedAt, BiConsumer<Object, Booking> onPaidCancelled);
	
	default boolean release(long bookingId, BookingStatus fromStatus, BookingStatus toStatus, long invalidatedAt, BiConsumer<Object, Booking> onPaidCancelled) {
		return this.release(null, bookingId, fromStatus, toStatus, invalidatedAt, onPaidCancelled);
	}
	
	// PAYMENT_HOLDING but expired (now - paymentStartTime >= paymentExpiryMs), oldest -> newest
	List<Booking> findExpiredHolds(long now, long paymentExpiryMs, int limit);
}
