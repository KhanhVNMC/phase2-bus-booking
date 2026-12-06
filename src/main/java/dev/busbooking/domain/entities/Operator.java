package dev.busbooking.domain.entities;

import dev.busbooking.domain.consts.ActiveStatus;

// a bus company
public record Operator(
	long id,
	String name,
	String address,
	String phone,
	String email,
	ActiveStatus status,
	long createdAt
) {}
