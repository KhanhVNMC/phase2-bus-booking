package dev.busbooking.api.dto.outbound;

import java.util.List;

import dev.busbooking.consts.BookingStatus;

public record BookingHistoryResponse(
	String id,
	String bookingCode,
	String tripId,
	String passengerName,
	String passengerPhone,
	int quantity,
	long totalAmount, // VND
	BookingStatus status,
	String bookedAt,
	// ours, not in the phase 1 contract
	List<String> seats, // ASSIGNED_SEATING: seat names, empty otherwise
	String paymentStartTime
) {}
