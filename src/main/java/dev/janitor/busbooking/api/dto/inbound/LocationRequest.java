package dev.janitor.busbooking.api.dto.inbound;

public record LocationRequest(
	String name,
	String province,
	String address
) {}
