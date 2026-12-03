package dev.janitor.busbooking.api.dto.outbound;

import dev.janitor.busbooking.consts.ActiveStatus;

public record RouteResponse(
	String id,
	LocationResponse origin,
	LocationResponse destination,
	int estimatedDurationMinutes,
	ActiveStatus status
) {}
