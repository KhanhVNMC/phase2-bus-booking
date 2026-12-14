package dev.busbooking.support;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.BiConsumer;

import dev.busbooking.domain.consts.BookingStatus;
import dev.busbooking.domain.consts.ReserveResult;
import dev.busbooking.domain.consts.SeatsType;
import dev.busbooking.domain.entities.Booking;
import dev.busbooking.domain.repos.durable.IBookingRepository;
import dev.busbooking.utils.QWordPtr;

public class InMemoryBookingRepository implements IBookingRepository {
	private final Map<Long, Booking> bookings = new LinkedHashMap<>();
	private final Set<Long> failReleaseIds = new HashSet<>();
	private final Object txToken = new Object();
	private ReserveResult reserveResult = ReserveResult.RESERVED;
	private Boolean forcedConfirmResult;
	private Boolean forcedReleaseResult;
	private int reserveCount;
	private int confirmCount;
	private int releaseCount;

	public Booking seed(Booking booking) {
		bookings.put(booking.id(), booking);
		return booking;
	}

	public void setReserveResult(ReserveResult reserveResult) {
		this.reserveResult = reserveResult;
	}

	public void setForcedConfirmResult(Boolean forcedConfirmResult) {
		this.forcedConfirmResult = forcedConfirmResult;
	}

	public void setForcedReleaseResult(Boolean forcedReleaseResult) {
		this.forcedReleaseResult = forcedReleaseResult;
	}

	public void failReleaseFor(long bookingId) {
		failReleaseIds.add(bookingId);
	}

	public int size() {
		return bookings.size();
	}

	public int reserveCount() {
		return reserveCount;
	}

	public int confirmCount() {
		return confirmCount;
	}

	public int releaseCount() {
		return releaseCount;
	}

	@Override
	public Optional<Booking> get(long bookingId) {
		return Optional.ofNullable(bookings.get(bookingId));
	}

	@Override
	public List<Booking> listByUser(QWordPtr totalBookings, long userId, Long pageIndex, Long pageSize) {
		List<Booking> result = new ArrayList<>();
		for (Booking booking : bookings.values()) {
			if (booking.userId() == userId) {
				result.add(booking);
			}
		}
		return result;
	}

	@Override
	public List<Booking> adminSearch(QWordPtr totalBookings, Long userId, Long tripId, BookingStatus status, Long pageIndex, Long pageSize) {
		List<Booking> result = new ArrayList<>();
		for (Booking booking : bookings.values()) {
			if (userId != null && booking.userId() != userId) {
				continue;
			}
			if (tripId != null && booking.tripId() != tripId) {
				continue;
			}
			if (status != null && booking.status() != status) {
				continue;
			}
			result.add(booking);
		}
		return result;
	}

	@Override
	public ReserveResult reserve(Booking booking, SeatsType seatsType) {
		reserveCount++;
		if (reserveResult != ReserveResult.RESERVED) {
			return reserveResult;
		}
		bookings.put(booking.id(), booking);
		return ReserveResult.RESERVED;
	}

	@Override
	public boolean confirm(Object existingTx, long bookingId, long now, long paymentExpiryMs) {
		confirmCount++;
		if (Boolean.FALSE.equals(forcedConfirmResult)) {
			return false;
		}
		Booking existing = bookings.get(bookingId);
		if (existing == null || existing.status() != BookingStatus.PAYMENT_HOLDING) {
			return Boolean.TRUE.equals(forcedConfirmResult);
		}
		if (forcedConfirmResult == null && (now - existing.paymentStartTime()) >= paymentExpiryMs) {
			return false;
		}
		Booking confirmed = new Booking(
			existing.id(),
			existing.bookingCode(),
			existing.userId(),
			existing.tripId(),
			existing.passengerName(),
			existing.passengerPhone(),
			existing.unitPrice(),
			existing.desiredAssignedSeats(),
			existing.desiredOpenSeatsCount(),
			existing.totalAmount(),
			BookingStatus.CONFIRMED,
			existing.paymentStartTime(),
			now,
			existing.invalidatedAt()
		);
		bookings.put(bookingId, confirmed);
		return true;
	}

	@Override
	public boolean release(
		Object existingTx,
		long bookingId,
		BookingStatus fromStatus,
		BookingStatus toStatus,
		long invalidatedAt,
		BiConsumer<Object, Booking> onPaidCancelled
	) {
		releaseCount++;
		if (Boolean.FALSE.equals(forcedReleaseResult) || failReleaseIds.contains(bookingId)) {
			return false;
		}
		Booking existing = bookings.get(bookingId);
		if (existing == null || existing.status() != fromStatus) {
			return Boolean.TRUE.equals(forcedReleaseResult);
		}
		Booking updated = new Booking(
			existing.id(),
			existing.bookingCode(),
			existing.userId(),
			existing.tripId(),
			existing.passengerName(),
			existing.passengerPhone(),
			existing.unitPrice(),
			existing.desiredAssignedSeats(),
			existing.desiredOpenSeatsCount(),
			existing.totalAmount(),
			toStatus,
			existing.paymentStartTime(),
			existing.bookedAt(),
			invalidatedAt
		);
		bookings.put(bookingId, updated);
		if (fromStatus == BookingStatus.CONFIRMED && toStatus == BookingStatus.CANCELLED && onPaidCancelled != null) {
			onPaidCancelled.accept(existingTx != null ? existingTx : txToken, updated);
		}
		return true;
	}

	@Override
	public List<Booking> findExpiredHolds(long now, long paymentExpiryMs, int limit) {
		List<Booking> expired = new ArrayList<>();
		for (Booking booking : bookings.values()) {
			if (booking.status() == BookingStatus.PAYMENT_HOLDING
				&& (now - booking.paymentStartTime()) >= paymentExpiryMs) {
				expired.add(booking);
				if (limit > 0 && expired.size() >= limit) {
					break;
				}
			}
		}
		return expired;
	}
}
