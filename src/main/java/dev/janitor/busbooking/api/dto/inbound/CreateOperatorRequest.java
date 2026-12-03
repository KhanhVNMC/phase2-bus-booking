package dev.janitor.busbooking.api.dto.inbound;

public record CreateOperatorRequest(
	String name,
	String address,
	String phone,
	String email
) {}
