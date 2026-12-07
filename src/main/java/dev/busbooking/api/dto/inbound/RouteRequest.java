package dev.busbooking.api.dto.inbound;

import dev.busbooking.domain.consts.ActiveStatus;

public record RouteRequest(
	String originId,
	String destinationId,
	Integer estimatedDurationMinutes,
	ActiveStatus status
) {}
