package dev.busbooking.domain.entities;

public record Location(
	long id,
	String name,
	String province,
	String address
) {}
