package dev.janitor.busbooking.api.dto.inbound;

public record CreateRouteRequest(
	String originId,
	String destinationId,
	Integer estimatedDurationMinutes
) {}
