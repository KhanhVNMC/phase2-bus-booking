package dev.janitor.busbooking.api.dto.inbound;

public record RegisterRequest(
	String fullName,
	String email,
	String password,
	String phone
) {}
