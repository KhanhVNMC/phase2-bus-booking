package dev.busbooking.api.dto.outbound;

// origin/destination are location names
public record RouteDetails(
	String origin,
	String destination,
	int estimatedDurationMinutes
) {}
