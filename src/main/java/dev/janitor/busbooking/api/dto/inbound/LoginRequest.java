package dev.janitor.busbooking.api.dto.inbound;

public record LoginRequest(
	String email,
	String password
) {}
