package dev.busbooking.impl.services;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import dev.busbooking.domain.consts.ActiveStatus;
import dev.busbooking.domain.consts.BookingStatus;
import dev.busbooking.domain.consts.LedgerEntryType;
import dev.busbooking.domain.consts.LedgerStatus;
import dev.busbooking.domain.consts.PaymentOutcome;
import dev.busbooking.domain.consts.ReserveResult;
import dev.busbooking.domain.consts.SeatsType;
import dev.busbooking.domain.consts.ServiceFailure;
import dev.busbooking.domain.consts.TripStatus;
import dev.busbooking.domain.consts.UserRole;
import dev.busbooking.domain.entities.Booking;
import dev.busbooking.domain.entities.PaymentLedgerEntry;
import dev.busbooking.domain.entities.SeatSet;
import dev.busbooking.domain.entities.Trip;
import dev.busbooking.domain.entities.User;
import dev.busbooking.domain.services.IBookingService.PaymentHold;
import dev.busbooking.domain.services.ServiceException;
import dev.busbooking.support.ImmediateTransactionExecutor;
import dev.busbooking.support.InMemoryBookingRepository;
import dev.busbooking.support.InMemoryPaymentLedgerRepository;
import dev.busbooking.support.InMemoryTripRepository;
import dev.busbooking.support.InMemoryUserRepository;
import dev.busbooking.support.StubPaymentServiceProvider;
import dev.busbooking.support.TestSettings;
import dev.busbooking.utils.Snowflake;

class BookingServiceTest {
	private static final long HOUR_MS = 60 * 60_000L;

	private TestSettings settings;
	private ImmediateTransactionExecutor txExec;
	private InMemoryBookingRepository bookings;
	private InMemoryTripRepository trips;
	private InMemoryUserRepository users;
	private InMemoryPaymentLedgerRepository ledger;
	private StubPaymentServiceProvider psp;
	private BookingService service;

	private long futureDeparture;

	@BeforeAll
	static void configureSnowflake() {
		Snowflake.configureGlobal(new Snowflake(0));
	}

	@BeforeEach
	void setUp() {
		settings = new TestSettings();
		txExec = new ImmediateTransactionExecutor();
		bookings = new InMemoryBookingRepository();
		trips = new InMemoryTripRepository();
		users = new InMemoryUserRepository();
		ledger = new InMemoryPaymentLedgerRepository();
		psp = new StubPaymentServiceProvider();

		futureDeparture = System.currentTimeMillis() + 3 * HOUR_MS;
		users.seed(new User(1L, "Alice Nguyen", "alice@example.com", "hash", "0901234567", UserRole.USER, ActiveStatus.ACTIVE, true, 1_000L, 1_000L));
		users.seed(new User(2L, "Bob Tran", "bob@example.com", "hash", "0907654321", UserRole.USER, ActiveStatus.ACTIVE, true, 1_000L, 1_000L));

		trips.seed(new Trip(10L, 1L, 1L, futureDeparture, futureDeparture + 2 * HOUR_MS, 150_000L, SeatsType.OPEN_SEATING, TripStatus.SCHEDULED, 1_000L, 15, 40, List.of(), 0, SeatSet.EMPTY));
		trips.seed(new Trip(11L, 1L, 2L, futureDeparture, futureDeparture + 2 * HOUR_MS, 200_000L, SeatsType.ASSIGNED_SEATING, TripStatus.SCHEDULED, 1_000L, 15, 8, List.of("A1", "A2", "B1", "B2", "C1", "C2", "D1", "D2"), 0, SeatSet.EMPTY));

		service = new BookingService(settings, txExec, bookings, trips, users, ledger, psp);
	}

	@Test
	void holdAssignedSeatingMapsCaseInsensitiveSeatsCallsPspAndCreatesPayInLedger() {
		PaymentHold hold = service.hold(1L, 11L, "  Passenger A  ", "+84 912.345-678", null, List.of(" b1 ", "a1"));

		Booking booking = hold.booking();
		assertTrue(booking.id() > 0);
		assertTrue(booking.bookingCode().startsWith("BK-"));
		assertEquals("Passenger A", booking.passengerName());
		assertEquals("0912345678", booking.passengerPhone());
		assertEquals(SeatSet.of(0, 2), booking.desiredAssignedSeats());
		assertEquals(400_000L, booking.totalAmount());
		assertEquals(BookingStatus.PAYMENT_HOLDING, booking.status());
		assertEquals(0L, booking.bookedAt());
		assertEquals("/pay/gateway/TXN-1", hold.paymentUrl());
		assertEquals(1, psp.intentCalls().size());
		assertEquals(400_000L, psp.intentCalls().getFirst().amountVnd());

		PaymentLedgerEntry entry = ledger.findByTxnId(null, "TXN-1").orElseThrow();
		assertEquals(LedgerEntryType.PAYMENT_IN, entry.entryType());
		assertEquals(LedgerStatus.PENDING, entry.status());
		assertEquals(400_000L, entry.amount());
		assertEquals(booking.id(), entry.bookingId());
	}

	@Test
	void holdOpenSeatingFallsBackToUserContactCallsPspAndCreatesLedger() {
		PaymentHold hold = service.hold(1L, 10L, null, "   ", 2, null);

		Booking booking = hold.booking();
		assertEquals("Alice Nguyen", booking.passengerName());
		assertEquals("0901234567", booking.passengerPhone());
		assertEquals(2, booking.desiredOpenSeatsCount());
		assertEquals(300_000L, booking.totalAmount());
		assertEquals(BookingStatus.PAYMENT_HOLDING, booking.status());
		assertEquals(1, psp.intentCalls().size());
		assertEquals(1, ledger.createCount());
	}

	@Test
	void holdAbandonsBookingAndSkipsLedgerWhenPspRejectsOrThrows() {
		psp.rejectIntentsWith(new RuntimeException("gateway timeout"));
		ServiceException rejected = assertThrows(ServiceException.class, () -> service.hold(1L, 10L, "A", "0901234567", 1, null));
		assertEquals(ServiceFailure.BUSINESS_ERROR, rejected.failure);
		assertEquals(1, bookings.releaseCount());
		assertEquals(BookingStatus.ABANDONED_PAYMENT, bookings.listByUser(null, 1L, null, null).getFirst().status());
		assertEquals(0, ledger.createCount());

		psp.rejectIntentsWith(null);
		psp.throwOnIntent(new RuntimeException("connection refused"));
		ServiceException thrown = assertThrows(ServiceException.class, () -> service.hold(2L, 10L, "B", "0901234567", 1, null));
		assertEquals(ServiceFailure.BUSINESS_ERROR, thrown.failure);
		assertEquals(2, bookings.releaseCount());
		assertEquals(BookingStatus.ABANDONED_PAYMENT, bookings.listByUser(null, 2L, null, null).getFirst().status());
		assertEquals(0, ledger.createCount());
	}

	@Test
	void holdAbandonsBookingWhenLedgerCreateReturnsFalse() {
		ledger.failNextCreate();
		ServiceException ex = assertThrows(ServiceException.class, () -> service.hold(1L, 10L, "A", "0901234567", 1, null));
		assertEquals(ServiceFailure.BUSINESS_ERROR, ex.failure);
		assertEquals(1, bookings.releaseCount());
		assertEquals(BookingStatus.ABANDONED_PAYMENT, bookings.listByUser(null, 1L, null, null).getFirst().status());
		assertEquals(0, ledger.createCount());
	}

	@Test
	void holdWithoutPaymentAndBookLegacySkipPspAndLedger() {
		PaymentHold hold = service.holdWithoutPayment(1L, 10L, "Alice", "0901234567", 2, null);
		assertEquals(BookingStatus.PAYMENT_HOLDING, hold.booking().status());
		assertNull(hold.paymentUrl());
		assertEquals(0L, hold.booking().bookedAt());

		@SuppressWarnings("deprecation")
		Booking legacy = service.bookLegacy(2L, 10L, "Bob", "0907654321", 1, null);
		assertEquals(BookingStatus.CONFIRMED, legacy.status());
		assertTrue(legacy.bookedAt() > 0);

		assertEquals(0, psp.intentCalls().size());
		assertEquals(0, ledger.createCount());
	}

	@Test
	void holdRejectsMissingEntitiesNonScheduledTripsAndPastCutoffWithoutPspOrLedger() {
		long now = System.currentTimeMillis();
		trips.seed(new Trip(12L, 1L, 1L, futureDeparture, futureDeparture + HOUR_MS, 100_000L, SeatsType.OPEN_SEATING, TripStatus.CANCELLED, 1_000L, 15, 40, List.of(), 0, SeatSet.EMPTY));
		trips.seed(new Trip(13L, 1L, 1L, futureDeparture, futureDeparture + HOUR_MS, 100_000L, SeatsType.OPEN_SEATING, TripStatus.IN_PROGRESS, 1_000L, 15, 40, List.of(), 0, SeatSet.EMPTY));
		trips.seed(new Trip(14L, 1L, 1L, now + 10 * 60_000L, now + HOUR_MS, 100_000L, SeatsType.OPEN_SEATING, TripStatus.SCHEDULED, 1_000L, 15, 40, List.of(), 0, SeatSet.EMPTY));

		assertEquals(ServiceFailure.NOT_FOUND, assertThrows(ServiceException.class, () -> service.hold(999L, 10L, "A", "0901234567", 1, null)).failure);
		assertEquals(ServiceFailure.NOT_FOUND, assertThrows(ServiceException.class, () -> service.hold(1L, 999L, "A", "0901234567", 1, null)).failure);
		assertEquals(ServiceFailure.BUSINESS_ERROR, assertThrows(ServiceException.class, () -> service.hold(1L, 12L, "A", "0901234567", 1, null)).failure);
		assertEquals(ServiceFailure.BUSINESS_ERROR, assertThrows(ServiceException.class, () -> service.hold(1L, 13L, "A", "0901234567", 1, null)).failure);
		assertEquals(ServiceFailure.TRIP_SALES_CLOSED, assertThrows(ServiceException.class, () -> service.hold(1L, 14L, "A", "0901234567", 1, null)).failure);

		assertEquals(0, bookings.reserveCount());
		assertEquals(0, psp.intentCalls().size());
		assertEquals(0, ledger.createCount());
	}

	@Test
	void holdRejectsInvalidSeatsAndQuantityWithoutPspOrLedger() {
		assertEquals(ServiceFailure.VALIDATION_ERROR, assertThrows(ServiceException.class, () -> service.hold(1L, 11L, "A", "0901234567", null, null)).failure);
		assertEquals(ServiceFailure.VALIDATION_ERROR, assertThrows(ServiceException.class, () -> service.hold(1L, 11L, "A", "0901234567", null, List.of())).failure);
		assertEquals(ServiceFailure.VALIDATION_ERROR, assertThrows(ServiceException.class, () -> service.hold(1L, 11L, "A", "0901234567", null, List.of("A1", "A2", "B1", "B2", "C1", "C2", "D1"))).failure);
		assertEquals(ServiceFailure.VALIDATION_ERROR, assertThrows(ServiceException.class, () -> service.hold(1L, 11L, "A", "0901234567", null, List.of("Z9"))).failure);
		assertEquals(ServiceFailure.VALIDATION_ERROR, assertThrows(ServiceException.class, () -> service.hold(1L, 11L, "A", "0901234567", null, List.of("A1", "a1"))).failure);
		assertEquals(ServiceFailure.VALIDATION_ERROR, assertThrows(ServiceException.class, () -> service.hold(1L, 11L, "A", "0901234567", null, List.of("   "))).failure);

		for (Integer invalidQty : new Integer[] { null, 0, -1, 7 }) {
			ServiceException ex = assertThrows(ServiceException.class, () -> service.hold(1L, 10L, "A", "0901234567", invalidQty, null));
			assertEquals(ServiceFailure.VALIDATION_ERROR, ex.failure);
		}

		assertEquals(0, bookings.reserveCount());
		assertEquals(0, psp.intentCalls().size());
		assertEquals(0, ledger.createCount());
	}

	@Test
	void holdMapsReserveFailuresWithoutCallingPspOrLedger() {
		bookings.setReserveResult(ReserveResult.ALREADY_HOLDING);
		assertEquals(ServiceFailure.CONFLICT, assertThrows(ServiceException.class, () -> service.hold(1L, 10L, "A", "0901234567", 1, null)).failure);

		bookings.setReserveResult(ReserveResult.SEATS_UNAVAILABLE);
		assertEquals(ServiceFailure.CONFLICT, assertThrows(ServiceException.class, () -> service.hold(1L, 11L, "A", "0901234567", null, List.of("A1"))).failure);
		assertEquals(ServiceFailure.INSUFFICIENT_SEATS, assertThrows(ServiceException.class, () -> service.hold(1L, 10L, "A", "0901234567", 1, null)).failure);

		assertEquals(0, psp.intentCalls().size());
		assertEquals(0, ledger.createCount());
	}

	@Test
	void settlePaymentRejectsUnknownTxnIdAndIgnoresDuplicateOrRefundOutWebhooks() {
		long now = System.currentTimeMillis();
		bookings.seed(booking(500L, 1L, 10L, BookingStatus.PAYMENT_HOLDING, now));
		ledger.seed(PaymentLedgerEntry.payIn(700L, 500L, 150_000L, "TXN-DUP", now));
		ledger.failFinalizeFor("TXN-DUP");
		ledger.seed(new PaymentLedgerEntry(701L, 500L, LedgerEntryType.REFUND_OUT, -150_000L, LedgerStatus.PENDING, "TXN-REF-1", "TXN-ORIG", now, now));

		assertEquals(ServiceFailure.UNAVAILABLE, assertThrows(ServiceException.class, () -> service.settlePayment("TXN-MISSING", PaymentOutcome.APPROVED)).failure);

		service.settlePayment("TXN-DUP", PaymentOutcome.APPROVED);
		service.settlePayment("TXN-REF-1", PaymentOutcome.APPROVED);

		assertEquals(LedgerStatus.SUCCEEDED, ledger.get(701L).orElseThrow().status());
		assertEquals(0, bookings.confirmCount());
		assertEquals(0, bookings.releaseCount());
		assertEquals(BookingStatus.PAYMENT_HOLDING, bookings.get(500L).orElseThrow().status());
	}

	@Test
	void settlePaymentAbandonsHoldOnDeclinedOrTimedOut() {
		long now = System.currentTimeMillis();
		bookings.seed(booking(500L, 1L, 10L, BookingStatus.PAYMENT_HOLDING, now));
		bookings.seed(booking(501L, 2L, 10L, BookingStatus.PAYMENT_HOLDING, now));
		ledger.seed(PaymentLedgerEntry.payIn(700L, 500L, 150_000L, "TXN-DEC", now));
		ledger.seed(PaymentLedgerEntry.payIn(701L, 501L, 150_000L, "TXN-TO", now));

		service.settlePayment("TXN-DEC", PaymentOutcome.DECLINED);
		service.settlePayment("TXN-TO", PaymentOutcome.TIMED_OUT);

		assertEquals(LedgerStatus.FAILED, ledger.get(700L).orElseThrow().status());
		assertEquals(LedgerStatus.FAILED, ledger.get(701L).orElseThrow().status());
		assertEquals(BookingStatus.ABANDONED_PAYMENT, bookings.get(500L).orElseThrow().status());
		assertEquals(BookingStatus.ABANDONED_PAYMENT, bookings.get(501L).orElseThrow().status());
		assertEquals(0, ledger.createCount());
	}

	@Test
	void settlePaymentConfirmsOnTimeApprovalWithoutRefund() {
		long now = System.currentTimeMillis();
		bookings.seed(booking(500L, 1L, 10L, BookingStatus.PAYMENT_HOLDING, now));
		ledger.seed(PaymentLedgerEntry.payIn(700L, 500L, 150_000L, "TXN-OK", now));

		service.settlePayment("TXN-OK", PaymentOutcome.APPROVED);

		assertEquals(LedgerStatus.SUCCEEDED, ledger.get(700L).orElseThrow().status());
		assertEquals(BookingStatus.CONFIRMED, bookings.get(500L).orElseThrow().status());
		assertEquals(0, ledger.createCount());
	}

	@Test
	void settlePaymentReleasesExpiredHoldAndCreatesRefundOnLateApproval() {
		long now = System.currentTimeMillis();
		long expiredStart = now - (settings.paymentHoldTtlSeconds + 60) * 1000L;
		bookings.seed(booking(500L, 1L, 10L, BookingStatus.PAYMENT_HOLDING, expiredStart));
		bookings.seed(booking(501L, 2L, 10L, BookingStatus.ABANDONED_PAYMENT, expiredStart));
		ledger.seed(PaymentLedgerEntry.payIn(700L, 500L, 150_000L, "TXN-LATE-HOLD", expiredStart));
		ledger.seed(PaymentLedgerEntry.payIn(701L, 501L, 300_000L, "TXN-LATE-SWEPT", expiredStart));

		service.settlePayment("TXN-LATE-HOLD", PaymentOutcome.APPROVED);
		service.settlePayment("TXN-LATE-SWEPT", PaymentOutcome.APPROVED);

		assertEquals(BookingStatus.ABANDONED_PAYMENT, bookings.get(500L).orElseThrow().status());
		assertEquals(1, bookings.releaseCount());
		assertEquals(2, ledger.createCount());
		assertEquals(txExec.txToken(), ledger.lastCreateTxContext());

		List<PaymentLedgerEntry> unissued = ledger.findUnissuedRefunds(10);
		assertEquals(2, unissued.size());
		assertEquals(-150_000L, unissued.get(0).amount());
		assertEquals("TXN-LATE-HOLD", unissued.get(0).refundingForTxnId());
		assertNull(unissued.get(0).txnId());
		assertEquals(-300_000L, unissued.get(1).amount());
		assertEquals("TXN-LATE-SWEPT", unissued.get(1).refundingForTxnId());
	}

	@Test
	void getEnforcesOwnerOrAdminAccessAndNotFound() {
		Booking saved = bookings.seed(booking(500L, 1L, 10L, BookingStatus.CONFIRMED, System.currentTimeMillis()));

		assertEquals(saved, service.get(1L, false, 500L));
		assertEquals(saved, service.get(99L, true, 500L));
		assertEquals(ServiceFailure.FORBIDDEN, assertThrows(ServiceException.class, () -> service.get(2L, false, 500L)).failure);
		assertEquals(ServiceFailure.NOT_FOUND, assertThrows(ServiceException.class, () -> service.get(1L, true, 999L)).failure);
	}

	@Test
	void cancelAbandonsHoldWithoutRefundAndCancelsConfirmedWithRefund() {
		long now = System.currentTimeMillis();
		bookings.seed(booking(500L, 1L, 10L, BookingStatus.PAYMENT_HOLDING, now));
		bookings.seed(booking(501L, 1L, 10L, BookingStatus.CONFIRMED, now));

		Booking abandoned = service.cancel(1L, false, 500L);
		assertEquals(BookingStatus.ABANDONED_PAYMENT, abandoned.status());
		assertEquals(0, ledger.queueRefundCalls());

		Booking cancelled = service.cancel(99L, true, 501L);
		assertEquals(BookingStatus.CANCELLED, cancelled.status());
		assertEquals(1, ledger.queueRefundCalls());
		assertEquals(501L, ledger.queuedRefundBookings().getFirst().id());
	}

	@Test
	void cancelRejectsForbiddenPastCutoffTerminalStateAndReleaseRace() {
		long now = System.currentTimeMillis();
		trips.seed(new Trip(15L, 1L, 1L, now + 5 * 60_000L, now + HOUR_MS, 100_000L, SeatsType.OPEN_SEATING, TripStatus.SCHEDULED, 1_000L, 15, 40, List.of(), 0, SeatSet.EMPTY));
		bookings.seed(booking(500L, 1L, 10L, BookingStatus.CONFIRMED, now));
		bookings.seed(booking(501L, 1L, 15L, BookingStatus.CONFIRMED, now));
		bookings.seed(booking(502L, 1L, 10L, BookingStatus.CANCELLED, now));
		bookings.seed(booking(503L, 1L, 10L, BookingStatus.ABANDONED_PAYMENT, now));

		assertEquals(ServiceFailure.NOT_FOUND, assertThrows(ServiceException.class, () -> service.cancel(1L, false, 999L)).failure);
		assertEquals(ServiceFailure.FORBIDDEN, assertThrows(ServiceException.class, () -> service.cancel(2L, false, 500L)).failure);
		assertEquals(ServiceFailure.TRIP_SALES_CLOSED, assertThrows(ServiceException.class, () -> service.cancel(1L, false, 501L)).failure);
		assertEquals(ServiceFailure.BUSINESS_ERROR, assertThrows(ServiceException.class, () -> service.cancel(1L, false, 502L)).failure);
		assertEquals(ServiceFailure.BUSINESS_ERROR, assertThrows(ServiceException.class, () -> service.cancel(1L, false, 503L)).failure);

		bookings.setForcedReleaseResult(false);
		assertEquals(ServiceFailure.BUSINESS_ERROR, assertThrows(ServiceException.class, () -> service.cancel(1L, false, 500L)).failure);
		assertEquals(0, ledger.queueRefundCalls());
	}

	@Test
	void sweepExpiredHoldsReleasesOnlyExpiredHoldsAndCountsSuccessfulReleases() {
		long now = System.currentTimeMillis();
		long expired = now - (settings.paymentHoldTtlSeconds + 10) * 1000L;
		bookings.seed(booking(500L, 1L, 10L, BookingStatus.PAYMENT_HOLDING, expired));
		bookings.seed(booking(501L, 2L, 10L, BookingStatus.PAYMENT_HOLDING, expired));
		bookings.seed(booking(502L, 3L, 10L, BookingStatus.PAYMENT_HOLDING, expired));
		bookings.seed(booking(503L, 4L, 10L, BookingStatus.PAYMENT_HOLDING, now));
		bookings.seed(booking(504L, 5L, 10L, BookingStatus.CONFIRMED, expired));
		bookings.failReleaseFor(501L);

		int swept = service.sweepExpiredHolds();

		assertEquals(2, swept);
		assertEquals(BookingStatus.ABANDONED_PAYMENT, bookings.get(500L).orElseThrow().status());
		assertEquals(BookingStatus.PAYMENT_HOLDING, bookings.get(501L).orElseThrow().status());
		assertEquals(BookingStatus.ABANDONED_PAYMENT, bookings.get(502L).orElseThrow().status());
		assertEquals(BookingStatus.PAYMENT_HOLDING, bookings.get(503L).orElseThrow().status());
		assertEquals(BookingStatus.CONFIRMED, bookings.get(504L).orElseThrow().status());
	}

	private static Booking booking(long id, long userId, long tripId, BookingStatus status, long paymentStartTime) {
		return new Booking(id, "BK-" + id, userId, tripId, "Alice", "0901234567", 150_000L, SeatSet.EMPTY, 1, 150_000L, status, paymentStartTime, status == BookingStatus.CONFIRMED ? paymentStartTime : 0L, 0L);
	}
}
