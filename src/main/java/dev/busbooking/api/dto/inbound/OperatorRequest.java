package dev.busbooking.api.dto.inbound;

import dev.busbooking.consts.ActiveStatus;

public record OperatorRequest(
	String name,
	String address,
	String phone,
	String email,
	ActiveStatus status
) {}
