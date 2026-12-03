package dev.janitor.busbooking.api.dto.inbound;

public record VerifyEmailRequest(
	String email,
	String code
) {}
