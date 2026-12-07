package dev.busbooking.api.dto.inbound;

import java.util.List;

import dev.busbooking.domain.consts.SeatsType;

// times are vietnam local "yyyy-MM-dd'T'HH:mm:ss"
public record TripRequest(
	String routeId,
	String vehicleId,
	String departureTime,
	String arrivalTime,
	Long price, // VND
	// == PHASE 2 EXCLUSIVE FIELDS BEGIN ==
	SeatsType seatsType, // nullable, defaults to OPEN
	Integer totalSeats, // OPEN_SEATING only
	List<String> maskedSeatNames, // ASSIGNED_SEATING only: vehicle seats not for sale
	Integer bookingCutoffMinutes // null = default (15), min 10, create only
) {}
