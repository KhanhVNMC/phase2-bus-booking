package dev.janitor.busbooking.api.dto.outbound;

public record LocationResponse(
	String id,
	String name,
	String province,
	String address
) {}
