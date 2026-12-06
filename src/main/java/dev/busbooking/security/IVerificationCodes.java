package dev.busbooking.security;

public interface IVerificationCodes {
	String generate();
	String digest(String email, String code);
}
