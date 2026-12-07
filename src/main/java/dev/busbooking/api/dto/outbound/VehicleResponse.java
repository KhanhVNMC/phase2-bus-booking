package dev.busbooking.api.dto.outbound;

import java.util.List;

import dev.busbooking.domain.consts.VehicleStatus;

public record VehicleResponse(
	String id,
	OperatorDetails operator,
	String licensePlate,
	String vehicleType,
	int seatCapacity,
	VehicleStatus status,
	String createdAt,
	// == PHASE 2 EXCLUSIVE FIELDS BEGIN ==
	List<String> seatLabels // empty = no layout
) {}
