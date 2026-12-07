package dev.busbooking.api.dto.outbound;

import dev.busbooking.domain.consts.ActiveStatus;

public record OperatorResponse(
	String id,
	String name,
	String address,
	String phone,
	String email,
	ActiveStatus status,
	String createdAt
) {}
