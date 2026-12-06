package dev.busbooking.repos;

public interface IVerificationCodes {
	String generate();
	String digest(String email, String code);
}
