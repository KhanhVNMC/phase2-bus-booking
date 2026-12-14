package dev.busbooking.api.dto.outbound;

import java.util.List;

import dev.busbooking.domain.consts.SeatsType;
import dev.busbooking.domain.consts.TripStatus;

// the whole thing is what the trip cache stores
public record TripResponse(
	String id,
	String routeId,
	String vehicleId,
	RouteDetails route,
	VehicleDetails vehicle,
	String origin,
	String destination,
	String vehicleType,
	String operatorName,
	String departureTime,
	String arrivalTime,
	long price, // VND
	int availableSeats,
	TripStatus status,
	// == PHASE 2 EXCLUSIVE FIELDS BEGIN ==
	boolean salesClosed, // cutoff (go 2 Trip to see)
	SeatsType seatsType,
	int totalSeats,
	List<String> assignedSeatNames, // ASSIGNED_SEATING: the seat map, empty otherwise
	List<String> bookedSeatNames // ASSIGNED_SEATING: taken seats, empty otherwise
) {}
