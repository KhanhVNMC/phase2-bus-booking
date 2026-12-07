package dev.busbooking.api.dto.inbound;

public record LoginRequest(
	String email,
	String password
) {}
