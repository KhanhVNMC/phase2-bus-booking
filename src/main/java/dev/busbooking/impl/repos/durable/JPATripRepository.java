package dev.busbooking.impl.repos.durable;

import jakarta.persistence.Query;

import java.util.function.BiConsumer;

import dev.busbooking.bootstrap.HibernateRuntime;
import dev.busbooking.domain.consts.BookingStatus;
import dev.busbooking.domain.consts.SeatsType;
import dev.busbooking.domain.consts.TripStatus;
import dev.busbooking.domain.entities.Booking;
import dev.busbooking.domain.entities.Trip;
import dev.busbooking.impl.entities.durable.BookingEntity;
import dev.busbooking.impl.entities.durable.TripEntity;
import dev.busbooking.domain.repos.durable.ITripRepository;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

public class JPATripRepository implements ITripRepository {

	private final HibernateRuntime runtime;
	
	public JPATripRepository(HibernateRuntime runtime) {
		this.runtime = runtime;
	}
	
	@Override
	public Optional<Trip> get(long tripId) {
		try (var man = runtime.openEntityManager()) {
			var query = man.createQuery("SELECT t FROM TripEntity t WHERE t.id = :trip_id", TripEntity.class);
			query.setParameter("trip_id", tripId);
			List<TripEntity> matchingTrips = query.getResultList();
			return matchingTrips.isEmpty() ? Optional.empty() : Optional.of(matchingTrips.getFirst().toModel());
		}
	}
	
	@Override
	public List<Trip> adminSearch(Long routeId, TripStatus status, Long departureFrom, Long departureTo) {
		String jpql = "SELECT t FROM TripEntity t WHERE 1 = 1";
		if (routeId != null) jpql += " AND t.routeId = :route_id";
		if (status != null) jpql += " AND t.status = :status";
		if (departureFrom != null) jpql += " AND t.departureTime >= :departure_from";
		if (departureTo != null) jpql += " AND t.departureTime < :departure_to";
		jpql += " ORDER BY t.departureTime";
		
		try (var man = runtime.openEntityManager()) {
			var query = man.createQuery(jpql, TripEntity.class);
			if (routeId != null) query.setParameter("route_id", routeId);
			if (status != null) query.setParameter("status", status);
			if (departureFrom != null) query.setParameter("departure_from", departureFrom);
			if (departureTo != null) query.setParameter("departure_to", departureTo);
			return toModels(query.getResultList());
		}
	}
	
	private static List<Trip> toModels(List<TripEntity> entities) {
		List<Trip> trips = new ArrayList<>();
		for (TripEntity entity : entities) {
			trips.add(entity.toModel());
		}
		return trips;
	}
	
	@Override
	public Trip create(Trip trip) {
		return runtime.transact(man -> {
			var entity = TripEntity.fromModel(trip);
			man.persist(entity);
			return entity.toModel();
		});
	}
	
	@Override
	public boolean update(Trip trip, long now) {
		return runtime.transact(man -> {
			int updatedRows;
			if (trip.seatsType() == SeatsType.ASSIGNED_SEATING) {
				// booked bits are all below the old total, so a total that does not shrink keeps them valid
				var update = man.createNativeQuery("""
					UPDATE trips SET
						route_id = :route_id,
						vehicle_id = :vehicle_id,
						departure_time = :departure_time,
						arrival_time = :arrival_time,
						price = :price,
						total_seats = :total_seats,
						-- the new vehicle's layout takes over, bit i -> its i-th sellable seat
						assigned_seat_names = :assigned_seat_names
					WHERE trip_id = :trip_id
						AND status = 'SCHEDULED'
						AND seats_type = 'ASSIGNED_SEATING'
						AND departure_time > :now
						AND :total_seats >= total_seats
				""");
				setUpdateParameters(update, trip, now);
				update.setParameter("assigned_seat_names", trip.assignedSeatNames().toArray(new String[0]));
				updatedRows = update.executeUpdate();
			} else {
				var update = man.createNativeQuery("""
					UPDATE trips SET
						route_id = :route_id,
						vehicle_id = :vehicle_id,
						departure_time = :departure_time,
						arrival_time = :arrival_time,
						price = :price,
						total_seats = :total_seats
					WHERE trip_id = :trip_id
						AND status = 'SCHEDULED'
						AND seats_type = 'OPEN_SEATING'
						AND departure_time > :now
						AND open_seating_booked <= :total_seats
				""");
				setUpdateParameters(update, trip, now);
				updatedRows = update.executeUpdate();
			}
			return updatedRows == 1;
		});
	}
	
	private static void setUpdateParameters(Query update, Trip trip, long now) {
		update.setParameter("trip_id", trip.id());
		update.setParameter("route_id", trip.routeId());
		update.setParameter("vehicle_id", trip.vehicleId());
		update.setParameter("departure_time", trip.departureTime());
		update.setParameter("arrival_time", trip.arrivalTime());
		update.setParameter("price", trip.price());
		update.setParameter("total_seats", trip.totalSeats());
		update.setParameter("now", now);
	}
	
	@SuppressWarnings("unchecked")
	@Override
	public boolean cancel(long tripId, long cancelledAt, BiConsumer<Object, List<Booking>> onPaidBookingsCancelled) {
		return runtime.transact(man -> {
			// takes the trip row lock first: reserve() and update() wait behind it and then see CANCELLED
			var cancelTrip = man.createNativeQuery("""
				UPDATE trips SET status = 'CANCELLED'
				WHERE trip_id = :trip_id AND status IN ('SCHEDULED', 'IN_PROGRESS')
			""");
			cancelTrip.setParameter("trip_id", tripId);
			int cancelledTrips = cancelTrip.executeUpdate();
			if (cancelledTrips != 1) {
				return false;
			}
			// the trip is dead, its booked counters are blind from here, so seats are not given back
			var abandonHolds = man.createNativeQuery("""
				UPDATE bookings SET status = 'ABANDONED_PAYMENT', invalidated_at = :cancelled_at
				WHERE trip_id = :trip_id AND status = 'PAYMENT_HOLDING'
			""");
			abandonHolds.setParameter("cancelled_at", cancelledAt);
			abandonHolds.setParameter("trip_id", tripId);
			abandonHolds.executeUpdate();
			
			// the status flip is the gate here too: a user cancelling the same booking right now
			// either flipped it first (and queued its own refund) or does not get it
			var cancelPaid = man.createNativeQuery("""
				UPDATE bookings SET status = 'CANCELLED', invalidated_at = :cancelled_at
				WHERE trip_id = :trip_id AND status = 'CONFIRMED'
				RETURNING *
			""", BookingEntity.class);
			cancelPaid.setParameter("cancelled_at", cancelledAt);
			cancelPaid.setParameter("trip_id", tripId);
			
			List<BookingEntity> cancelledEntities = cancelPaid.getResultList();
			if (onPaidBookingsCancelled != null && !cancelledEntities.isEmpty()) {
				List<Booking> cancelledBookings = new ArrayList<>(cancelledEntities.size());
				for (BookingEntity entity : cancelledEntities) {
					cancelledBookings.add(entity.toModel());
				}
				onPaidBookingsCancelled.accept(man, cancelledBookings);
			}
			return true;
		});
	}
	
	@Override
	public int moveDepartedToInProgress(long now) {
		return runtime.transact(man -> {
			var start = man.createNativeQuery("""
				UPDATE trips SET status = 'IN_PROGRESS'
				WHERE status = 'SCHEDULED'  
				  AND departure_time <= :now
			""");
			start.setParameter("now", now);
			return start.executeUpdate();
		});
	}
	
	@Override
	public int moveArrivedToCompleted(long now, long bufferMs) {
		// if you want to know what the buffer time does, search for "bursts into flames"
		// now >= arrival time + buffer
		// -> arrival time + buffer <= now
		return runtime.transact(man -> {
			var complete = man.createNativeQuery("""
				UPDATE trips SET status = 'COMPLETED'
				WHERE status = 'IN_PROGRESS' 
				  AND arrival_time <= :now - :buffer_ms 
			""");
			complete.setParameter("buffer_ms", bufferMs);
			complete.setParameter("now", now);
			return complete.executeUpdate();
		});
	}
	
	@Override
	public boolean hasActiveBookings(long tripId) {
		try (var man = runtime.openEntityManager()) {
			var query = man.createQuery("""
				SELECT count(b) FROM BookingEntity b
				WHERE b.tripId = :trip_id AND b.status IN (:holding, :confirmed)
			""", Long.class);
			query.setParameter("trip_id", tripId);
			query.setParameter("holding", BookingStatus.PAYMENT_HOLDING);
			query.setParameter("confirmed", BookingStatus.CONFIRMED);
			long activeBookings = query.getSingleResult();
			return activeBookings > 0;
		}
	}
}
