package dev.busbooking.api.dto.outbound;

import dev.busbooking.domain.consts.ActiveStatus;

public record RouteResponse(
	String id,
	LocationResponse origin,
	LocationResponse destination,
	int estimatedDurationMinutes,
	ActiveStatus status
) {}
