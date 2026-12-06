package dev.busbooking.api.dto.inbound;

import java.util.List;

public record BookingRequest(
	String tripId,
	String passengerName,
	String passengerPhone,
	Integer quantity, // OPEN_SEATING
	// == PHASE 2 EXCLUSIVE FIELDS BEGIN ==
	List<String> seats // ASSIGNED_SEATING: seat names
) {}
