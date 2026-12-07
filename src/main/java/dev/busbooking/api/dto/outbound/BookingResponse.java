package dev.busbooking.api.dto.outbound;

import java.util.List;

import dev.busbooking.domain.consts.BookingStatus;

public record BookingResponse(
	String id,
	String bookingCode,
	String tripId,
	String passengerName,
	String passengerPhone,
	int quantity, // open count or number of assigned seats
	long unitPrice, // VND
	long totalAmount, // VND
	BookingStatus status,
	String bookedAt, // null unless CONFIRMED/CANCELLED after paying
	// == PHASE 2 EXCLUSIVE FIELDS BEGIN ==
	List<String> seats, // ASSIGNED_SEATING: seat names, empty otherwise
	String paymentStartTime,
    String paymentUrl // chi xuat hien o POST /api/bookings de dan nguoi dung den trang thanh toan
) {}
