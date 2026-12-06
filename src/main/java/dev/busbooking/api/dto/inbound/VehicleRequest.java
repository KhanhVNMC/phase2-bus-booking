package dev.busbooking.api.dto.inbound;

import java.util.List;

import dev.busbooking.domain.consts.VehicleStatus;

public record VehicleRequest(
	String operatorId,
	String licensePlate,
	String vehicleType,
	Integer seatCapacity,
	VehicleStatus status,
	// == PHASE 2 EXCLUSIVE FIELDS BEGIN ==
	List<String> seatLabels // optional layout; null = open seating only
) {}
