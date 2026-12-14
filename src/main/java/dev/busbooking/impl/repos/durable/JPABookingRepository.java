package dev.busbooking.impl.repos.durable;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.BiConsumer;

import org.jetbrains.annotations.Nullable;

import dev.busbooking.domain.consts.BookingStatus;
import dev.busbooking.domain.consts.ReserveResult;
import dev.busbooking.domain.consts.SeatsType;
import dev.busbooking.domain.entities.Booking;
import dev.busbooking.impl.entities.durable.BookingEntity;
import dev.busbooking.impl.toolkit.HibernateToolkit;
import dev.busbooking.domain.repos.durable.IBookingRepository;
import dev.busbooking.utils.QWordPtr;

public class JPABookingRepository implements IBookingRepository {
	// this is the constraint NAME, not the ddl
	public static final String ONE_HOLD_PER_USER_IDX = "uq_bookings_one_hold_per_user";
	// this one is (kinda obvious is it); this one is basically a conditional constraint
	// allowing at most 1 PAYMENT_HOLDING booking per user (prevents 2 holds from 1 user)
	// a lost concurrent insert would throw and roll the entire transaction back
	public static final String ONE_HOLD_PER_USER_DDL = """
		CREATE UNIQUE INDEX IF NOT EXISTS %s ON bookings (user_id) 
		WHERE status = 'PAYMENT_HOLDING'
	""".formatted(ONE_HOLD_PER_USER_IDX);
	
	private final HibernateToolkit db;
	
	public JPABookingRepository(HibernateToolkit db) {
		this.db = db;
	}
	
	@Override
	public Optional<Booking> get(long bookingId) {
		try (var man = db.openEntityManager()) {
			BookingEntity entity = man.find(BookingEntity.class, bookingId);
			return entity == null ? Optional.empty() : Optional.of(entity.toModel());
		}
	}
	
	@Override
	public List<Booking> listByUser(@Nullable QWordPtr totalBookings, long userId, Long pageIndex, Long pageSize) {
		String cond = "WHERE b.userId = :user_id";
		try (var man = db.openEntityManager()) {
			var query = man.createQuery(
				"SELECT b FROM BookingEntity b " + cond + " ORDER BY b.id DESC",
				BookingEntity.class
			);
			query.setParameter("user_id", userId);
			// this is extremely loose, but i dont care
			if (pageIndex != null && pageSize != null && totalBookings != null) {
				query.setFirstResult((int) (pageIndex * pageSize));
				query.setMaxResults((int) (long)(pageSize));
				// only count when we NEED to count
				totalBookings.i64 = man.createQuery(
					"SELECT COUNT(b) FROM BookingEntity b " + cond, 
					Long.class
				).setParameter("user_id", userId)
				.getSingleResult();
			}
			return toModels(query.getResultList());
		}
	}
	
	@Override
	public List<Booking> adminSearch(@Nullable QWordPtr totalBookings, Long userId, Long tripId, BookingStatus status, Long pageIndex, Long pageSize) {
		String cond = "WHERE 1 = 1";
		if (userId != null) cond += " AND b.userId = :user_id";
		if (tripId != null) cond += " AND b.tripId = :trip_id";
		if (status != null) cond += " AND b.status = :status";
		
		try (var man = db.openEntityManager()) {
			var query = man.createQuery(
				"SELECT b FROM BookingEntity b " + cond + " ORDER BY b.id DESC", 
				BookingEntity.class
			);
			if (userId != null) query.setParameter("user_id", userId);
			if (tripId != null) query.setParameter("trip_id", tripId);
			if (status != null) query.setParameter("status", status);
			// this is extremely loose, but i dont care
			if (pageIndex != null && pageSize != null && totalBookings != null) {
				query.setFirstResult((int) (pageIndex * pageSize));
				query.setMaxResults((int) (long)(pageSize));
				// only count when we NEED to count
				totalBookings.i64 = man.createQuery(
					"SELECT COUNT(b) FROM BookingEntity b " + cond, 
					Long.class
				).setParameter("user_id", userId)
				.setParameter("trip_id", tripId)
				.setParameter("status", status)
				.getSingleResult();
			}
			return toModels(query.getResultList());
		}
	}
	
	@Override
	public ReserveResult reserve(Booking booking, SeatsType seatsType) {
		try {
			return this.claimAndInsert(booking, seatsType);
		} catch (RuntimeException e) {
			// the partial unique index is the real guard, a check before the insert would race
			// db magic, dont mind it
			if (HibernateToolkit.isConstraintViolation(e, ONE_HOLD_PER_USER_IDX)) {
				return ReserveResult.ALREADY_HOLDING;
			}
			throw e;
		}
	}
	
	private ReserveResult claimAndInsert(Booking booking, SeatsType seatsType) {
		return db.transact(man -> {
			int updatedRows;
			if (seatsType == SeatsType.ASSIGNED_SEATING) {
				// every assiggned seating; the desired mask must not be occupied
				// basically, a "seat map" is just a foking bitset128 (2 longs)
				// set = reserved, clear = free, basically, all the desired seats must be free:
				// if ((current & desired) == 0) { OK! }
				var claim = man.createNativeQuery("""
					UPDATE trips SET
						assigned_seating_booked_lo = assigned_seating_booked_lo | :seats_lo,
						assigned_seating_booked_hi = assigned_seating_booked_hi | :seats_hi
					WHERE trip_id = :trip_id
						AND status = 'SCHEDULED'
						AND seats_type = 'ASSIGNED_SEATING'
						AND (assigned_seating_booked_lo & :seats_lo) = 0
						AND (assigned_seating_booked_hi & :seats_hi) = 0
				""");
				claim.setParameter("seats_lo", booking.desiredAssignedSeats().lo());
				claim.setParameter("seats_hi", booking.desiredAssignedSeats().hi());
				claim.setParameter("trip_id", booking.tripId());
				updatedRows = claim.executeUpdate();
			} else {
				// for open seating (chicken pen/free range), just check the count
				var claim = man.createNativeQuery("""
					UPDATE trips SET
						open_seating_booked = open_seating_booked + :seat_count
					WHERE trip_id = :trip_id
						AND status = 'SCHEDULED'
						AND seats_type = 'OPEN_SEATING'
						AND open_seating_booked + :seat_count <= total_seats
				""");
				claim.setParameter("trip_id", booking.tripId());
				claim.setParameter("seat_count", booking.desiredOpenSeatsCount());
				updatedRows = claim.executeUpdate();
			}
			if (updatedRows != 1) {
				return ReserveResult.SEATS_UNAVAILABLE; // probably gone already
			}
			// if this insert throws, transact rolls the entire seat claim back with it
			man.persist(BookingEntity.fromModel(booking));
			man.flush(); // flushed here so a violation throws inside the tx that we can catch, not somewhere else
			return ReserveResult.RESERVED;
		});
	}
	
	// basically this flips to CONFIRMED only fi the user current status is paying (ticket is being held)
	// and the payment deadline has not reached yet (current time is passed via now)
	@Override
	public boolean confirm(Object existingTx, long bookingId, long now, long paymentExpiryMs) {
		return db.transactJoining(existingTx, man -> {
			var update = man.createQuery("""
				UPDATE BookingEntity b SET b.status = :confirmed, b.bookedAt = :now
				WHERE b.id = :booking_id AND b.status = :holding AND (:now - b.paymentStartTime) < :payment_expiry_ms
			""");
			update.setParameter("confirmed", BookingStatus.CONFIRMED);
			update.setParameter("booking_id", bookingId);
			update.setParameter("holding", BookingStatus.PAYMENT_HOLDING);
			update.setParameter("now", now);
			update.setParameter("payment_expiry_ms", paymentExpiryMs);
			int updatedRows = update.executeUpdate();
			return updatedRows == 1;
		});
	}
	
	// either the user cancelled their ticket/booking or they abandoned it mid way (skemmer)
	// onPaidCancelled is invoked only if CONFIRMED -> CANCELLED, ignored otherwise
	@Override
	public boolean release(Object existingTx, 
		long bookingId, BookingStatus fromStatus, BookingStatus toStatus, long invalidatedAt, 
		@Nullable BiConsumer<Object, Booking> onPaidCancelled
	) {
		boolean abandoningHold = fromStatus == BookingStatus.PAYMENT_HOLDING && toStatus == BookingStatus.ABANDONED_PAYMENT;
		boolean cancellingPaid = fromStatus == BookingStatus.CONFIRMED && toStatus == BookingStatus.CANCELLED;
		if (!abandoningHold && !cancellingPaid) {
			throw new IllegalArgumentException("Release cannot go from " + fromStatus + " to " + toStatus);
		}
		
		return db.transactJoining(existingTx, man -> {
			// the status flip is the gate: n concurrent releasers exactly one sees 1 row
			var statusFlip = man.createQuery("""
				UPDATE BookingEntity b SET b.status = :to_status, b.invalidatedAt = :invalidated_at
				WHERE b.id = :booking_id AND b.status = :from_status
			""");
			statusFlip.setParameter("to_status", toStatus);
			statusFlip.setParameter("from_status", fromStatus);
			statusFlip.setParameter("invalidated_at", invalidatedAt);
			statusFlip.setParameter("booking_id", bookingId);
			int flippedRows = statusFlip.executeUpdate();
			if (flippedRows != 1) {
				return false;
			}
			
			// trip id, seats and seats type never change after creation, so a plain read is fine here
			Booking booking = man.find(BookingEntity.class, bookingId).toModel();
			var typeQuery = man.createNativeQuery("SELECT seats_type FROM trips WHERE trip_id = :trip_id");
			typeQuery.setParameter("trip_id", booking.tripId());
			SeatsType seatsType = SeatsType.valueOf((String) typeQuery.getSingleResult());
			
			int releasedRows;
			if (seatsType == SeatsType.ASSIGNED_SEATING) {
				// every seat of this booking must still be booked (because THIS is holding it)
				// if yes then just flip them to zero to "free em up for the next victim"
				var release = man.createNativeQuery("""
					UPDATE trips SET
						assigned_seating_booked_lo = assigned_seating_booked_lo & ~(:seats_lo),
						assigned_seating_booked_hi = assigned_seating_booked_hi & ~(:seats_hi)
					WHERE trip_id = :trip_id
						AND assigned_seating_booked_lo & :seats_lo = :seats_lo
						AND assigned_seating_booked_hi & :seats_hi = :seats_hi
				""");
				release.setParameter("trip_id", booking.tripId());
				release.setParameter("seats_lo", booking.desiredAssignedSeats().lo());
				release.setParameter("seats_hi", booking.desiredAssignedSeats().hi());
				releasedRows = release.executeUpdate();
			} else {
				// a subtraction, thats it (thats the whole phase 1 btw)
				var release = man.createNativeQuery("""
					UPDATE trips SET
						open_seating_booked = open_seating_booked - :seat_count
					WHERE trip_id = :trip_id
					  AND open_seating_booked >= :seat_count
				""");
				release.setParameter("trip_id", booking.tripId());
				release.setParameter("seat_count", booking.desiredOpenSeatsCount());
				releasedRows = release.executeUpdate();
			}
			boolean seatsReleased = releasedRows == 1;
			if (!seatsReleased) {
				// the booking held seats the trip does not have
				throw new IllegalStateException("Booked seats out of sync for booking " + bookingId);
			}
			if (cancellingPaid && onPaidCancelled != null) {
				// same transaction as the flip: a paid cancel without its refund can never be committed
				onPaidCancelled.accept(man, booking); // jank engineering to prevent layer leaking
				// i hate my life
			}
			return true;
		});
	}
	
	// basically as the user didnt pay for a seat, after a point it turns into a DoS attack
	// this cleans it up
	@Override
	public List<Booking> findExpiredHolds(long now, long paymentExpiryMs, int limit) {
		try (var man = db.openEntityManager()) {
			// now - ent.paymentStartTime >= expiry
			// <=> ent.paymentStartTime <= now - expiry
			var query = man.createQuery("""
				SELECT b FROM BookingEntity b
				WHERE b.status = :holding AND b.paymentStartTime <= :expired_before
				ORDER BY b.paymentStartTime
			""", BookingEntity.class);
			query.setParameter("holding", BookingStatus.PAYMENT_HOLDING);
			query.setParameter("expired_before", now - paymentExpiryMs); // everything before this stamp is expired
			if (limit > 0) query.setMaxResults(limit);
			return toModels(query.getResultList());
		}
	}
	
	private static List<Booking> toModels(List<BookingEntity> entities) {
		List<Booking> bookings = new ArrayList<>();
		for (BookingEntity entity : entities) {
			bookings.add(entity.toModel());
		}
		return bookings;
	}
}
