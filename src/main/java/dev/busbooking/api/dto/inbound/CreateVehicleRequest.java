package dev.busbooking.api.dto.inbound;

import java.util.List;

public record CreateVehicleRequest(
	String operatorId,
	String licensePlate,
	String vehicleType,
	Integer seatCapacity,
	// == PHASE 2 EXCLUSIVE FIELDS BEGIN ==
	List<String> seatLabels // optional layout; null = open seating only
) {}
