package dev.busbooking.impl.repos.cached;

import java.util.List;
import java.util.Optional;
import java.util.function.BiConsumer;

import dev.busbooking.domain.consts.TripStatus;
import dev.busbooking.domain.entities.Booking;
import dev.busbooking.domain.entities.Trip;
import dev.busbooking.domain.repos.durable.ITripRepository;

// forwards everything; a successful admin edit or cancel files a premium ticket (deleted right now)
// i know this is not an OOP class but this is the decorator pattern
public class CacheTicketingTripRepository implements ITripRepository {
	private final ITripRepository trips;
	private final TripCacheInvalidationQueue invalidationQueue;
	
	public CacheTicketingTripRepository(ITripRepository trips, TripCacheInvalidationQueue invalidationQueue) {
		this.trips = trips;
		this.invalidationQueue = invalidationQueue;
	}
	
	@Override
	public Optional<Trip> get(long tripId) {
		return trips.get(tripId);
	}
	
	@Override
	public List<Trip> adminSearch(Long routeId, TripStatus status, Long departureFrom, Long departureTo) {
		return trips.adminSearch(routeId, status, departureFrom, departureTo);
	}
	
	@Override
	public Trip create(Trip trip) {
		return trips.create(trip); // nothing cached for a trip that doesnt not exist yet, after this it does
	}
	
	@Override
	public boolean update(Trip trip, long now) {
		boolean updated = trips.update(trip, now);
		if (updated) {
			// an admin update will bust the cache immedaitey
			invalidationQueue.premium(trip.id());
		}
		return updated;
	}
	
	@Override
	public boolean cancel(long tripId, long cancelledAt, BiConsumer<Object, List<Booking>> onPaidBookingsCancelled) {
		boolean cancelled = trips.cancel(tripId, cancelledAt, onPaidBookingsCancelled);
		if (cancelled) {
			// cancel will bust too, since it basically makes the trip disappears
			invalidationQueue.premium(tripId);
		}
		return cancelled;
	}
	
	// no tickets: the view goes stale for a TTL at most, and a trip on the road is rarely viewed anyway
	@Override
	public int moveDepartedToInProgress(long now) {
		return trips.moveDepartedToInProgress(now);
	}
	
	@Override
	public int moveArrivedToCompleted(long now, long bufferMs) {
		return trips.moveArrivedToCompleted(now, bufferMs);
	}
	
	@Override
	public boolean hasActiveBookings(long tripId) {
		return trips.hasActiveBookings(tripId);
	}
}
