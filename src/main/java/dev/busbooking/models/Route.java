package dev.busbooking.models;

import dev.busbooking.consts.ActiveStatus;

// A -> B, no time, no bus
public record Route(
	long id,
	long originId,
	long destinationId,
	int estimatedDurationMinutes,
	ActiveStatus status
) {}
