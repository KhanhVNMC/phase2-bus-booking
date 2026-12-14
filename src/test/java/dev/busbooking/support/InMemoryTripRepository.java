package dev.busbooking.support;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.BiConsumer;

import dev.busbooking.domain.consts.SeatsType;
import dev.busbooking.domain.consts.TripStatus;
import dev.busbooking.domain.entities.Booking;
import dev.busbooking.domain.entities.Trip;
import dev.busbooking.domain.repos.durable.ITripRepository;

public class InMemoryTripRepository implements ITripRepository {
	private final Map<Long, Trip> trips = new LinkedHashMap<>();
	private final Map<Long, List<Booking>> paidBookingsByTrip = new HashMap<>();
	private final Set<Long> tripsWithActiveBookings = new HashSet<>();
	private final Object txToken = new Object();
	private boolean forceUpdateFalse;
	private int createCount;
	private int updateCount;
	private int cancelCount;
	private long lastCompletionBufferMs;

	public Trip seed(Trip trip) {
		trips.put(trip.id(), trip);
		return trip;
	}

	public void setPaidBookings(long tripId, List<Booking> paidBookings) {
		paidBookingsByTrip.put(tripId, List.copyOf(paidBookings));
	}

	public void setHasActiveBookings(long tripId, boolean hasActive) {
		if (hasActive) {
			tripsWithActiveBookings.add(tripId);
		} else {
			tripsWithActiveBookings.remove(tripId);
		}
	}

	public void setForceUpdateFalse(boolean forceUpdateFalse) {
		this.forceUpdateFalse = forceUpdateFalse;
	}

	public int size() {
		return trips.size();
	}

	public int createCount() {
		return createCount;
	}

	public int updateCount() {
		return updateCount;
	}

	public int cancelCount() {
		return cancelCount;
	}

	public long lastCompletionBufferMs() {
		return lastCompletionBufferMs;
	}

	@Override
	public Optional<Trip> get(long tripId) {
		return Optional.ofNullable(trips.get(tripId));
	}

	@Override
	public List<Trip> adminSearch(Long routeId, TripStatus status, Long departureFrom, Long departureTo) {
		List<Trip> results = new ArrayList<>();
		for (Trip trip : trips.values()) {
			if (routeId != null && trip.routeId() != routeId) {
				continue;
			}
			if (status != null && trip.status() != status) {
				continue;
			}
			if (departureFrom != null && trip.departureTime() < departureFrom) {
				continue;
			}
			if (departureTo != null && trip.departureTime() >= departureTo) {
				continue;
			}
			results.add(trip);
		}
		return results;
	}

	@Override
	public Trip create(Trip trip) {
		createCount++;
		trips.put(trip.id(), trip);
		return trip;
	}

	@Override
	public boolean update(Trip trip, long now) {
		updateCount++;
		if (forceUpdateFalse) {
			return false;
		}
		Trip current = trips.get(trip.id());
		if (current == null || current.status() != TripStatus.SCHEDULED || current.departureTime() <= now) {
			return false;
		}
		if (current.seatsType() == SeatsType.ASSIGNED_SEATING && trip.totalSeats() < current.totalSeats()) {
			return false;
		}
		if (current.seatsType() == SeatsType.OPEN_SEATING && current.openSeatingBooked() > trip.totalSeats()) {
			return false;
		}
		Trip updated = new Trip(
			current.id(),
			trip.routeId(),
			trip.vehicleId(),
			trip.departureTime(),
			trip.arrivalTime(),
			trip.price(),
			current.seatsType(),
			current.status(),
			current.createdAt(),
			current.bookingCutoffMinutes(),
			trip.totalSeats(),
			trip.assignedSeatNames(),
			current.openSeatingBooked(),
			current.assignedSeatingBooked()
		);
		trips.put(current.id(), updated);
		return true;
	}

	@Override
	public boolean cancel(long tripId, long cancelledAt, BiConsumer<Object, List<Booking>> onPaidBookingsCancelled) {
		cancelCount++;
		Trip current = trips.get(tripId);
		if (current == null || (current.status() != TripStatus.SCHEDULED && current.status() != TripStatus.IN_PROGRESS)) {
			return false;
		}
		Trip cancelled = new Trip(
			current.id(),
			current.routeId(),
			current.vehicleId(),
			current.departureTime(),
			current.arrivalTime(),
			current.price(),
			current.seatsType(),
			TripStatus.CANCELLED,
			current.createdAt(),
			current.bookingCutoffMinutes(),
			current.totalSeats(),
			current.assignedSeatNames(),
			current.openSeatingBooked(),
			current.assignedSeatingBooked()
		);
		trips.put(tripId, cancelled);
		List<Booking> paidBookings = paidBookingsByTrip.getOrDefault(tripId, List.of());
		if (onPaidBookingsCancelled != null && !paidBookings.isEmpty()) {
			onPaidBookingsCancelled.accept(txToken, paidBookings);
		}
		return true;
	}

	@Override
	public int moveDepartedToInProgress(long now) {
		int moved = 0;
		for (Trip trip : new ArrayList<>(trips.values())) {
			if (trip.status() == TripStatus.SCHEDULED && trip.departureTime() <= now) {
				trips.put(trip.id(), withStatus(trip, TripStatus.IN_PROGRESS));
				moved++;
			}
		}
		return moved;
	}

	@Override
	public int moveArrivedToCompleted(long now, long bufferMs) {
		lastCompletionBufferMs = bufferMs;
		int moved = 0;
		for (Trip trip : new ArrayList<>(trips.values())) {
			if (trip.status() == TripStatus.IN_PROGRESS && trip.arrivalTime() <= now - bufferMs) {
				trips.put(trip.id(), withStatus(trip, TripStatus.COMPLETED));
				moved++;
			}
		}
		return moved;
	}

	@Override
	public boolean hasActiveBookings(long tripId) {
		return tripsWithActiveBookings.contains(tripId);
	}

	private static Trip withStatus(Trip trip, TripStatus status) {
		return new Trip(
			trip.id(),
			trip.routeId(),
			trip.vehicleId(),
			trip.departureTime(),
			trip.arrivalTime(),
			trip.price(),
			trip.seatsType(),
			status,
			trip.createdAt(),
			trip.bookingCutoffMinutes(),
			trip.totalSeats(),
			trip.assignedSeatNames(),
			trip.openSeatingBooked(),
			trip.assignedSeatingBooked()
		);
	}
}
