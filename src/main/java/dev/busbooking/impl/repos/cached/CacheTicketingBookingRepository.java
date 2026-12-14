package dev.busbooking.impl.repos.cached;

import java.util.List;
import java.util.Optional;
import java.util.function.BiConsumer;

import org.jetbrains.annotations.Nullable;

import dev.busbooking.domain.consts.BookingStatus;
import dev.busbooking.domain.consts.ReserveResult;
import dev.busbooking.domain.consts.SeatsType;
import dev.busbooking.domain.entities.Booking;
import dev.busbooking.domain.repos.durable.IBookingRepository;
import dev.busbooking.utils.QWordPtr;

// forwards everything; a successful seat change files an economy ticket for its trip
// confirm does not move seats, so it files nothing
public class CacheTicketingBookingRepository implements IBookingRepository {
	private final IBookingRepository bookings;
	private final TripCacheInvalidationQueue invalidationQueue;
	
	public CacheTicketingBookingRepository(IBookingRepository bookings, TripCacheInvalidationQueue invalidationQueue) {
		this.bookings = bookings;
		this.invalidationQueue = invalidationQueue;
	}
	
	@Override
	public Optional<Booking> get(long bookingId) {
		return bookings.get(bookingId);
	}
	
	@Override
	public List<Booking> listByUser(@Nullable QWordPtr totalBookings, long userId, Long pageIndex, Long pageSize) {
		return bookings.listByUser(totalBookings, userId, pageIndex, pageSize);
	}

	@Override
	public List<Booking> adminSearch(@Nullable QWordPtr totalBookings, Long userId, Long tripId, BookingStatus status, Long pageIndex, Long pageSize) {
		return bookings.adminSearch(totalBookings, userId, tripId, status, pageIndex, pageSize);
	}
	
	@Override
	public ReserveResult reserve(Booking booking, SeatsType seatsType) {
		ReserveResult reserved = bookings.reserve(booking, seatsType);
		if (reserved == ReserveResult.RESERVED) {
			// a reserve is not a top priority thing to punch through the cache, so put it 
			// in economy class
			invalidationQueue.economy(booking.tripId());
		}
		return reserved;
	}
	
	@Override
	public boolean confirm(Object existingTx, long bookingId, long now, long paymentExpiryMs) {
		return bookings.confirm(existingTx, bookingId, now, paymentExpiryMs);
	}
	
	@Override
	public boolean release(Object existingTx, long bookingId, BookingStatus fromStatus, BookingStatus toStatus, long invalidatedAt, BiConsumer<Object, Booking> onPaidCancelled) {
		boolean released = bookings.release(existingTx, bookingId, fromStatus, toStatus, invalidatedAt, onPaidCancelled);
		if (released) {
			// trip id never changes after creation, a plain read is fine
			Optional<Booking> booking = bookings.get(bookingId);
			if (booking.isPresent()) {
				// a release is too not a top priority thing to punch through the cache, so put it 
				// in economy class
				invalidationQueue.economy(booking.get().tripId());
			}
		}
		return released;
	}
	
	@Override
	public List<Booking> findExpiredHolds(long now, long paymentExpiryMs, int limit) {
		return bookings.findExpiredHolds(now, paymentExpiryMs, limit);
	}
}
