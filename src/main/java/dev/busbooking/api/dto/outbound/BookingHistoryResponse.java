package dev.busbooking.api.dto.outbound;

import java.util.List;

import dev.busbooking.domain.consts.BookingStatus;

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
	// == PHASE 2 EXCLUSIVE FIELDS BEGIN ==
	List<String> seats, // ASSIGNED_SEATING: seat names, empty otherwise
	String paymentStartTime
) {}
