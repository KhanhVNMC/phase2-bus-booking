package dev.busbooking.domain.entities;

import dev.busbooking.domain.consts.ActiveStatus;
import dev.busbooking.domain.consts.UserRole;

public record User(
	long id,
	String fullName,
	String email,
	String passwordHash,
	String phone,
	UserRole role,
	ActiveStatus status,
	boolean emailVerified,
	long createdAt,
	long updatedAt
) {}
