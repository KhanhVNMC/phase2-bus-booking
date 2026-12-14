package dev.busbooking.domain.entities;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

import dev.busbooking.domain.consts.LedgerEntryType;
import dev.busbooking.domain.consts.LedgerStatus;
import dev.busbooking.domain.consts.SeatsType;
import dev.busbooking.domain.consts.TripStatus;
import dev.busbooking.domain.consts.UserRole;
import dev.busbooking.domain.consts.VehicleStatus;
import dev.busbooking.domain.services.IAuthService;

class DomainModelLogicTest {

	@Test
	void payInCreatesPositivePendingEntry() {
		PaymentLedgerEntry fromPositive = PaymentLedgerEntry.payIn(1L, 10L, 250_000L, "TXN-1", 1_700_000_000L);
		PaymentLedgerEntry fromNegative = PaymentLedgerEntry.payIn(2L, 10L, -250_000L, "TXN-2", 1_700_000_000L);

		assertEquals(LedgerEntryType.PAYMENT_IN, fromPositive.entryType());
		assertEquals(250_000L, fromPositive.amount());
		assertEquals(250_000L, fromNegative.amount());
		assertEquals(LedgerStatus.PENDING, fromPositive.status());
		assertEquals("TXN-1", fromPositive.txnId());
		assertNull(fromPositive.refundingForTxnId());
		assertEquals(1_700_000_000L, fromPositive.createdAt());
		assertEquals(1_700_000_000L, fromPositive.updatedAt());
	}

	@Test
	void refundCreatesNegativePendingEntryWithoutTxnId() {
		PaymentLedgerEntry fromPositive = PaymentLedgerEntry.refund(3L, 10L, 250_000L, "TXN-1", 1_700_000_500L);
		PaymentLedgerEntry fromNegative = PaymentLedgerEntry.refund(4L, 10L, -250_000L, "TXN-1", 1_700_000_500L);

		assertEquals(LedgerEntryType.REFUND_OUT, fromPositive.entryType());
		assertEquals(-250_000L, fromPositive.amount());
		assertEquals(-250_000L, fromNegative.amount());
		assertEquals(LedgerStatus.PENDING, fromPositive.status());
		assertNull(fromPositive.txnId());
		assertEquals("TXN-1", fromPositive.refundingForTxnId());
		assertEquals(1_700_000_500L, fromPositive.createdAt());
		assertEquals(1_700_000_500L, fromPositive.updatedAt());
	}

	@Test
	void tripPublicViewComputesAvailableAndBookedSeatsForAssignedSeating() {
		Trip trip = new Trip(
			100L, 200L, 300L, 1_800_000_000L, 1_800_010_000L, 150_000L,
			SeatsType.ASSIGNED_SEATING, TripStatus.SCHEDULED, 1_790_000_000L, 15,
			4, List.of("A1", "A2", "B1", "B2"),
			99, SeatSet.of(0, 2)
		);
		TripPublicView view = new TripPublicView(trip, "Ha Noi", "Da Nang", 720, "Sleeper", 4, "Phuong Trang");

		assertEquals(2, view.availableSeats());
		assertEquals(List.of("A1", "B1"), view.bookedSeatNames());
	}

	@Test
	void tripPublicViewComputesAvailableAndEmptyBookedNamesForOpenSeating() {
		Trip trip = new Trip(
			101L, 200L, 301L, 1_800_000_000L, 1_800_010_000L, 120_000L,
			SeatsType.OPEN_SEATING, TripStatus.SCHEDULED, 1_790_000_000L, 15,
			40, List.of("A1", "A2"),
			12, SeatSet.of(0, 1)
		);
		TripPublicView view = new TripPublicView(trip, "Ha Noi", "Hai Phong", 120, "Coach", 40, "Hai Au");

		assertEquals(28, view.availableSeats());
		assertEquals(List.of(), view.bookedSeatNames());
	}

	@Test
	void vehicleHasSeatLayoutOnlyWhenLabelsPresent() {
		Vehicle nullLabels = new Vehicle(1L, 10L, "51B-000.01", "Coach", 40, null, VehicleStatus.ACTIVE, 1L);
		Vehicle emptyLabels = new Vehicle(2L, 10L, "51B-000.02", "Coach", 40, List.of(), VehicleStatus.ACTIVE, 1L);
		Vehicle withLabels = new Vehicle(3L, 10L, "51B-000.03", "Sleeper", 2, List.of("A1", "A2"), VehicleStatus.ACTIVE, 1L);

		assertFalse(nullLabels.hasSeatLayout());
		assertFalse(emptyLabels.hasSeatLayout());
		assertTrue(withLabels.hasSeatLayout());
	}

	@Test
	void principalIsAdminAllowsAdminAndSuperAdminOnly() {
		assertFalse(new IAuthService.Principal(1L, UserRole.USER).isAdmin());
		assertTrue(new IAuthService.Principal(2L, UserRole.ADMIN).isAdmin());
		assertTrue(new IAuthService.Principal(3L, UserRole.SUPER_ADMIN).isAdmin());
	}
}
