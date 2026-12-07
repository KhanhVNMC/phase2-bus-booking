package dev.busbooking.api.dto.outbound;

import dev.busbooking.domain.consts.UserRole;

public record UserResponse(
	String id,
	String fullName,
	String email,
	String phone,
	UserRole role,
	boolean emailVerified
) {}
