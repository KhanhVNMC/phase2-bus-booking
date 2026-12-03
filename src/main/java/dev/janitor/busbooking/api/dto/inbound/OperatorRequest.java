package dev.janitor.busbooking.api.dto.inbound;

import dev.janitor.busbooking.consts.ActiveStatus;

public record OperatorRequest(
	String name,
	String address,
	String phone,
	String email,
	ActiveStatus status
) {}
