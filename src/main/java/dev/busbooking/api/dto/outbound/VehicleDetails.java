package dev.busbooking.api.dto.outbound;

public record VehicleDetails(
	String vehicleType,
	int seatCapacity,
	String operatorName
) {}
