package dev.busbooking.models;

import dev.busbooking.consts.ActiveStatus;
import dev.busbooking.consts.UserRole;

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
