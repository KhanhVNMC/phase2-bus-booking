package dev.janitor.busbooking.api.dto.inbound;

public record UpdateProfileRequest(
	String fullName,
	String phone
) {}
