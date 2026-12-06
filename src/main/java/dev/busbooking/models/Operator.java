package dev.busbooking.models;

import dev.busbooking.consts.ActiveStatus;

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
