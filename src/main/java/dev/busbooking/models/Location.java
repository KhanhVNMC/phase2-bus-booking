package dev.busbooking.models;

public record Location(
	long id,
	String name,
	String province,
	String address
) {}
