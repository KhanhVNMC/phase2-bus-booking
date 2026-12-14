package dev.busbooking.domain.entities;

import java.util.List;

import dev.busbooking.domain.consts.SeatsType;
import dev.busbooking.domain.consts.TripStatus;

// one bus, one route, one departure
public record Trip(
	long id,
	long routeId,
	long vehicleId,
	long departureTime,
	long arrivalTime,
	long price, // per seat, VND
	SeatsType seatsType,
	TripStatus status,
	long createdAt,
	int bookingCutoffMinutes, // no booking/cancel after departure - this, frozen at creation
	
	int totalSeats, // kept in sync even with assigned seats (== assignedSeatNames.size())
	List<String> assignedSeatNames, // vehicle layout minus the masked seats, frozen at creation; blind if OPEN_SEATING
	
	int openSeatingBooked, // blind if ASSIGNED_SEATING
	SeatSet assignedSeatingBooked // bit i -> assignedSeatNames[i]; blind if OPEN_SEATING
) {
	public boolean hasSalesClosed() {
		return this.hasSalesClosed(System.currentTimeMillis());
	}
	
	public boolean hasSalesClosed(long now) {
		return now >= this.departureTime() - this.bookingCutoffMinutes() * 60_000L;
	}
}
