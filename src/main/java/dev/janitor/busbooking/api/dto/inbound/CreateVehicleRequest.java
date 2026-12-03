package dev.janitor.busbooking.api.dto.inbound;

import java.util.List;

public record CreateVehicleRequest(
	String operatorId,
	String licensePlate,
	String vehicleType,
	Integer seatCapacity,
	// ours, not in the phase 1 contract
	List<String> seatLabels // optional layout; null = open seating only
) {}
