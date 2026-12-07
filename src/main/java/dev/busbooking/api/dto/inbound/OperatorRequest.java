package dev.busbooking.api.dto.inbound;

import dev.busbooking.domain.consts.ActiveStatus;

public record OperatorRequest(
	String name,
	String address,
	String phone,
	String email,
	ActiveStatus status
) {}
