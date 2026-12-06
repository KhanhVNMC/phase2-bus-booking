package dev.busbooking.api.dto.inbound;

import dev.busbooking.consts.ActiveStatus;

public record RouteRequest(
	String originId,
	String destinationId,
	Integer estimatedDurationMinutes,
	ActiveStatus status
) {}
