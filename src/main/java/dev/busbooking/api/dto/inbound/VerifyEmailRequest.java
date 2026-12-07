package dev.busbooking.api.dto.inbound;

public record VerifyEmailRequest(
	String email,
	String code
) {}
