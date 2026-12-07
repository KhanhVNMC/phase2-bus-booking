package dev.busbooking.domain.security;

public interface IVerificationCodes {
	String generate();
	String digest(String email, String code);
}
