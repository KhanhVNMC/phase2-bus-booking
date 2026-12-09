package dev.busbooking.domain.repos.durable;

import java.util.List;
import java.util.function.BiConsumer;

import dev.busbooking.domain.consts.TripStatus;
import dev.busbooking.domain.entities.Booking;
import dev.busbooking.domain.entities.Trip;

import java.util.Optional;

public interface ITripRepository {
	Optional<Trip> get(long tripId);
	
	List<Trip> adminSearch(Long routeId, TripStatus status, Long departureFrom, Long departureTo);
	
	Trip create(Trip trip);
	
	// route, vehicle, times, price and total seats; ASSIGNED_SEATING also replaces the seat names (vehicle swap)
	// never touches status, seats type, cutoff or the booked state
	// false = trip gone, not SCHEDULED, already departed (departure_time <= now),
	// or the new seats cannot hold the old ones (OPEN: booked > new total, ASSIGNED: new total < old total)
	boolean update(Trip trip, long now);
	
	// SCHEDULED | IN_PROGRESS -> CANCELLED, holds -> ABANDONED_PAYMENT, paid -> CANCELLED + a full refund each
	// all or nothing. false = trip gone or already COMPLETED / CANCELLED
	boolean cancel(long tripId, long cancelledAt, BiConsumer<Object, List<Booking>> onPaidBookingsCancelled);
	
	// SCHEDULED -> IN_PROGRESS once departure_time <= now; ret how many moved
	int moveDepartedToInProgress(long now);
	
	// IN_PROGRESS -> COMPLETED once arrival_time + bufferMs <= now; ret how many moved
	// the whole reason a buffer is needed is for customers' """rights""" (not us, sadly)
	// if buffer = 0, once arrival_time comes, the trip is marked as COMPLETED, that fits intuitively, right?, right?
	// but picture this: if a bus cắm đầu vào đường Láng lúc 6 giờ chiều, then the estimated arrival time could be
	// WAYYYY off. During that time, while the bus is still on the road, if it gets into an accident and the entire thing bursts into flames,
	// customers wouldn't be able to get their money back (chances are they'd be dead anyway, but we have to prepare for the worst-case scenario: everybody survives).
	// the admins would want to issue a trip-wide cancellation (refunding everybody), but refunds are only available 
	// while the trip is IN_PROGRESS, not when it is COMPLETED
	int moveArrivedToCompleted(long now, long bufferMs);
	
	// any PAYMENT_HOLDING or CONFIRMED booking on it
	boolean hasActiveBookings(long tripId);
}
