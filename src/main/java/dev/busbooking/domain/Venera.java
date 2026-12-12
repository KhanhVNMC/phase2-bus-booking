package dev.busbooking.domain;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.util.regex.Pattern;

import dev.busbooking.domain.services.ServiceException;
import dev.busbooking.utils.Sputnik;

// one of the later successors of Sputnik (Спутник)
// Venera 1 rode on a satellite, that's why it's nicknamed Heavy Sputnik
public class Venera { // aka Тяжёлый Спутник 
	private static final Pattern EMAIL_PATTERN = Pattern.compile("[^@\\s]+@[^@\\s]+\\.[^@\\s]+");
	private static final Pattern PHONE_PATTERN = Pattern.compile("0[0-9]{9,10}"); // vietnamese phone fmt
	
	// trimmed, 1...maxLength chars, no control characters
	public static String requireText(String value, String fieldName, int maxLength) {
		String trimmed = Sputnik.trimToNull(value);
		if (trimmed == null) {
			throw ServiceException.invalid(fieldName + " is required");
		}
		if (trimmed.length() > maxLength) {
			throw ServiceException.invalid(fieldName + " must be at most " + maxLength + " characters");
		}
		for (int i = 0; i < trimmed.length(); ++i) {
			if (Character.isISOControl(trimmed.charAt(i))) {
				throw ServiceException.invalid(fieldName + " must not contain control characters");
			}
		}
		return trimmed;
	}
	
	// trimmed + lowercased, at most 100 chars
	public static String requireEmail(String value, String fieldName) {
		String email = Venera.requireText(value, fieldName, 100);
		email = Sputnik.toLower(email);
		if (!EMAIL_PATTERN.matcher(email).matches()) {
			throw ServiceException.invalid(fieldName + " is not a valid email");
		}
		return email;
	}
	
	// trimmed, spaces/dots/dashes dropped, +84 -> 0
	public static String requirePhone(String value, String fieldName) {
		String phone = Venera.requireText(value, fieldName, 20);
		phone = phone.replace(" ", "");
		phone = phone.replace(".", "");
		phone = phone.replace("-", "");
		if (phone.startsWith("+84")) {
			phone = "0" + phone.substring(3);
		}
		if (!PHONE_PATTERN.matcher(phone).matches()) {
			throw ServiceException.invalid(fieldName + " is not a valid vietnamese phone number");
		}
		return phone;
	}
	
	public static int requireRange(Integer value, String fieldName, int min, int max) {
		if (value == null) {
			throw ServiceException.invalid(fieldName + " is required");
		}
		if (value < min || value > max) {
			throw ServiceException.invalid(fieldName + " must be between " + min + " and " + max);
		}
		return value;
	}
	
	public static Long parseTime(String value, String fieldName) {
		if (value == null || value.isBlank()) {
			return null;
		}
		try {
			return LocalDateTime.parse(value.trim(), Sputnik.DATE_TIME).atZone(Sputnik.VIETNAM).toInstant().toEpochMilli();
		} catch (DateTimeParseException e) {
			throw ServiceException.invalid(fieldName + " must look like 2026-12-31T08:30:00");
		}
	}
	
	public static long[] dayWindow(String date, String fieldName) {
		if (date == null || date.isBlank()) {
			return null;
		}
		long dayStart;
		try {
			dayStart = LocalDate.parse(date.trim()).atStartOfDay(Sputnik.VIETNAM).toInstant().toEpochMilli();
		} catch (DateTimeParseException e) {
			throw ServiceException.invalid(fieldName + " must look like 2026-12-31");
		}
		return new long[] { dayStart, dayStart + (24L * 60L * 60L * 1000L) };
	}
}
