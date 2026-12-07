package dev.busbooking.domain.entities;

import dev.busbooking.domain.consts.ActiveStatus;

// A -> B, no time, no bus
public record Route(
	long id,
	long originId,
	long destinationId,
	int estimatedDurationMinutes,
	ActiveStatus status
) {}
