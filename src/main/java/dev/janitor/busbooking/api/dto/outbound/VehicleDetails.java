package dev.janitor.busbooking.api.dto.outbound;

public record VehicleDetails(
	String vehicleType,
	int seatCapacity,
	String operatorName
) {}
