package dev.busbooking.integration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.IntFunction;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import dev.busbooking.composition.HibernateRuntime;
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
import dev.busbooking.domain.entities.Location;
import dev.busbooking.domain.entities.Operator;
import dev.busbooking.domain.entities.PaymentLedgerEntry;
import dev.busbooking.domain.entities.Route;
import dev.busbooking.domain.entities.SeatSet;
import dev.busbooking.domain.entities.Trip;
import dev.busbooking.domain.entities.User;
import dev.busbooking.domain.entities.Vehicle;
import dev.busbooking.domain.services.IBookingService.PaymentHold;
import dev.busbooking.domain.services.ServiceException;
import dev.busbooking.impl.externals.FakePaymentServiceProvider;
import dev.busbooking.impl.repos.durable.JPABookingRepository;
import dev.busbooking.impl.repos.durable.JPALocationRepository;
import dev.busbooking.impl.repos.durable.JPAOperatorRepository;
import dev.busbooking.impl.repos.durable.JPAPaymentLedgerRepository;
import dev.busbooking.impl.repos.durable.JPARouteRepository;
import dev.busbooking.impl.repos.durable.JPATripPublicViewRepository;
import dev.busbooking.impl.repos.durable.JPATripRepository;
import dev.busbooking.impl.repos.durable.JPAUserRepository;
import dev.busbooking.impl.repos.durable.JPAVehicleRepository;
import dev.busbooking.impl.services.BookingService;
import dev.busbooking.impl.services.TripService;
import dev.busbooking.impl.toolkit.HibernateToolkit;
import dev.busbooking.integration.IntegrationTestSupport.CleanupTracker;
import dev.busbooking.integration.IntegrationTestSupport.IntegrationSettings;
import dev.busbooking.utils.Snowflake;

class BookingConcurrencyIT {
	private static HibernateRuntime hibernate;
	private static HibernateToolkit db;

	private String tag;
	private CleanupTracker tracker;
	private JPAUserRepository userRepo;
	private JPALocationRepository locationRepo;
	private JPAOperatorRepository operatorRepo;
	private JPARouteRepository routeRepo;
	private JPAVehicleRepository vehicleRepo;
	private JPATripRepository tripRepo;
	private JPABookingRepository bookingRepo;
	private JPAPaymentLedgerRepository ledgerRepo;
	private BookingService bookingService;
	private TripService tripService;

	private Route route;
	private Vehicle openVehicle;
	private Vehicle assignedVehicle;

	@BeforeAll
	static void startPostgres() {
		hibernate = IntegrationTestSupport.requirePostgres();
		db = IntegrationTestSupport.toolkit(hibernate);
	}

	@AfterAll
	static void stopPostgres() {
		if (hibernate != null) {
			hibernate.close();
		}
	}

	@BeforeEach
	void setUp() {
		tag = IntegrationTestSupport.newTag();
		tracker = new CleanupTracker();

		userRepo = new JPAUserRepository(db);
		locationRepo = new JPALocationRepository(db);
		operatorRepo = new JPAOperatorRepository(db);
		routeRepo = new JPARouteRepository(db);
		vehicleRepo = new JPAVehicleRepository(db);
		tripRepo = new JPATripRepository(db);
		bookingRepo = new JPABookingRepository(db);
		ledgerRepo = new JPAPaymentLedgerRepository(db);

		IntegrationSettings settings = IntegrationTestSupport.defaultSettings();
		bookingService = new BookingService(
			settings,
			db,
			bookingRepo,
			tripRepo,
			userRepo,
			ledgerRepo,
			new FakePaymentServiceProvider("/pay/gateway/")
		);
		tripService = new TripService(
			settings,
			tripRepo,
			new JPATripPublicViewRepository(db),
			routeRepo,
			vehicleRepo,
			ledgerRepo
		);

		Location origin = IntegrationTestSupport.seedLocation(locationRepo, tracker, "Origin " + tag, "Ha Noi", "Addr 1 " + tag);
		Location destination = IntegrationTestSupport.seedLocation(locationRepo, tracker, "Dest " + tag, "Da Nang", "Addr 2 " + tag);
		Operator operator = IntegrationTestSupport.seedOperator(operatorRepo, tracker, tag, "Op " + tag);
		route = IntegrationTestSupport.seedRoute(routeRepo, tracker, origin.id(), destination.id());
		openVehicle = IntegrationTestSupport.seedVehicle(vehicleRepo, tracker, tag + "a", operator.id(), 40, List.of());
		assignedVehicle = IntegrationTestSupport.seedVehicle(vehicleRepo, tracker, tag + "b", operator.id(), 4, List.of("A1", "A2", "B1", "B2"));
	}

	@AfterEach
	void tearDown() {
		tracker.cleanupPostgres(db);
	}

	@Test
	void concurrentOpenSeatingBookingCannotOversellLastSeat() throws Exception {
		Trip trip = IntegrationTestSupport.seedTrip(tripRepo, tracker, route.id(), openVehicle.id(), SeatsType.OPEN_SEATING, 1, List.of());
		List<User> users = seedUsers(4);

		List<ReserveResult> results = runConcurrently(4, index -> {
			long now = System.currentTimeMillis();
			Booking candidate = new Booking(
				Snowflake.get().nextId(),
				"BK-" + UUID.randomUUID().toString().replace("-", "").substring(0, 20),
				users.get(index).id(),
				trip.id(),
				"Passenger " + index,
				"0901234567",
				trip.price(),
				SeatSet.EMPTY,
				1,
				trip.price(),
				BookingStatus.PAYMENT_HOLDING,
				now,
				0L,
				0L
			);
			return bookingRepo.reserve(candidate, SeatsType.OPEN_SEATING);
		});

		long reserved = results.stream().filter(r -> r == ReserveResult.RESERVED).count();
		long unavailable = results.stream().filter(r -> r == ReserveResult.SEATS_UNAVAILABLE).count();
		assertEquals(1L, reserved);
		assertEquals(3L, unavailable);
		assertEquals(1, tripRepo.get(trip.id()).orElseThrow().openSeatingBooked());
		assertEquals(1, bookingRepo.adminSearch(null, null, trip.id(), null, null, null).size());
	}

	@Test
	void concurrentAssignedSeatingBookingCannotDoubleBookSameSeat() throws Exception {
		Trip trip = IntegrationTestSupport.seedTrip(tripRepo, tracker, route.id(), assignedVehicle.id(), SeatsType.ASSIGNED_SEATING, 4, List.of("A1", "A2", "B1", "B2"));
		List<User> users = seedUsers(4);

		List<ReserveResult> results = runConcurrently(4, index -> {
			long now = System.currentTimeMillis();
			Booking candidate = new Booking(
				Snowflake.get().nextId(),
				"BK-" + UUID.randomUUID().toString().replace("-", "").substring(0, 20),
				users.get(index).id(),
				trip.id(),
				"Passenger " + index,
				"0901234567",
				trip.price(),
				SeatSet.of(0),
				0,
				trip.price(),
				BookingStatus.PAYMENT_HOLDING,
				now,
				0L,
				0L
			);
			return bookingRepo.reserve(candidate, SeatsType.ASSIGNED_SEATING);
		});

		long reserved = results.stream().filter(r -> r == ReserveResult.RESERVED).count();
		long unavailable = results.stream().filter(r -> r == ReserveResult.SEATS_UNAVAILABLE).count();
		assertEquals(1L, reserved);
		assertEquals(3L, unavailable);
		assertEquals(SeatSet.of(0), tripRepo.get(trip.id()).orElseThrow().assignedSeatingBooked());
		assertEquals(1, bookingRepo.adminSearch(null, null, trip.id(), null, null, null).size());
	}

	@Test
	void concurrentHoldsBySameUserEnforcePartialUniqueIndex() throws Exception {
		User user = IntegrationTestSupport.seedUser(userRepo, tracker, tag, "single", UserRole.USER, true);
		Trip trip1 = IntegrationTestSupport.seedTrip(tripRepo, tracker, route.id(), openVehicle.id(), SeatsType.OPEN_SEATING, 10, List.of());
		Trip trip2 = IntegrationTestSupport.seedTrip(tripRepo, tracker, route.id(), openVehicle.id(), SeatsType.OPEN_SEATING, 10, List.of());
		long[] tripIds = { trip1.id(), trip2.id() };

		List<String> outcomes = runConcurrently(2, index -> {
			try {
				PaymentHold hold = bookingService.hold(user.id(), tripIds[index], "Alice", "0901234567", 1, null);
				assertEquals(BookingStatus.PAYMENT_HOLDING, hold.booking().status());
				return "HELD";
			} catch (ServiceException ex) {
				assertEquals(ServiceFailure.CONFLICT, ex.failure);
				return "CONFLICT";
			}
		});

		assertEquals(1L, outcomes.stream().filter("HELD"::equals).count());
		assertEquals(1L, outcomes.stream().filter("CONFLICT"::equals).count());
		assertEquals(1, bookingRepo.adminSearch(null, user.id(), null, BookingStatus.PAYMENT_HOLDING, null, null).size());
		int totalBooked = tripRepo.get(trip1.id()).orElseThrow().openSeatingBooked()
			+ tripRepo.get(trip2.id()).orElseThrow().openSeatingBooked();
		assertEquals(1, totalBooked);
	}

	@Test
	void concurrentDuplicatePaymentWebhooksConfirmExactlyOnce() throws Exception {
		User user = IntegrationTestSupport.seedUser(userRepo, tracker, tag, "payer", UserRole.USER, true);
		Trip trip = IntegrationTestSupport.seedTrip(tripRepo, tracker, route.id(), openVehicle.id(), SeatsType.OPEN_SEATING, 10, List.of());
		PaymentHold hold = bookingService.hold(user.id(), trip.id(), "Alice", "0901234567", 2, null);
		String txnId = extractTxnId(hold.paymentUrl());

		List<String> outcomes = runConcurrently(2, index -> {
			bookingService.settlePayment(txnId, PaymentOutcome.APPROVED);
			return "OK";
		});

		assertEquals(List.of("OK", "OK"), outcomes);
		assertEquals(BookingStatus.CONFIRMED, bookingRepo.get(hold.booking().id()).orElseThrow().status());
		PaymentLedgerEntry payIn = ledgerRepo.findByTxnId(null, txnId).orElseThrow();
		assertEquals(LedgerStatus.SUCCEEDED, payIn.status());
		assertEquals(1L, countLedgerRowsForBooking(hold.booking().id()));
	}

	@Test
	void tripCancelAtomicallyCancelsBookingsAndQueuesRefundOnlyForConfirmed() {
		User paidUser = IntegrationTestSupport.seedUser(userRepo, tracker, tag, "paid", UserRole.USER, true);
		User holdUser = IntegrationTestSupport.seedUser(userRepo, tracker, tag, "hold", UserRole.USER, true);
		Trip trip = IntegrationTestSupport.seedTrip(tripRepo, tracker, route.id(), openVehicle.id(), SeatsType.OPEN_SEATING, 10, List.of());

		PaymentHold paidHold = bookingService.hold(paidUser.id(), trip.id(), "Paid User", "0901234567", 2, null);
		String paidTxnId = extractTxnId(paidHold.paymentUrl());
		bookingService.settlePayment(paidTxnId, PaymentOutcome.APPROVED);

		PaymentHold unpaidHold = bookingService.holdWithoutPayment(holdUser.id(), trip.id(), "Hold User", "0901234568", 1, null);

		Trip cancelledTrip = tripService.cancel(trip.id());

		assertEquals(TripStatus.CANCELLED, cancelledTrip.status());
		assertEquals(BookingStatus.CANCELLED, bookingRepo.get(paidHold.booking().id()).orElseThrow().status());
		assertEquals(BookingStatus.ABANDONED_PAYMENT, bookingRepo.get(unpaidHold.booking().id()).orElseThrow().status());

		List<PaymentLedgerEntry> paidBookingRefunds = findRefundRowsForBooking(paidHold.booking().id());
		assertEquals(1, paidBookingRefunds.size());
		PaymentLedgerEntry refund = paidBookingRefunds.getFirst();
		assertEquals(LedgerEntryType.REFUND_OUT, refund.entryType());
		assertEquals(LedgerStatus.PENDING, refund.status());
		assertNull(refund.txnId());
		assertEquals(paidTxnId, refund.refundingForTxnId());
		assertEquals(-paidHold.booking().totalAmount(), refund.amount());
		assertTrue(findRefundRowsForBooking(unpaidHold.booking().id()).isEmpty());
	}

	private List<User> seedUsers(int count) {
		List<User> list = new ArrayList<>(count);
		for (int i = 0; i < count; i++) {
			list.add(IntegrationTestSupport.seedUser(userRepo, tracker, tag, "u" + i, UserRole.USER, true));
		}
		return list;
	}

	private long countLedgerRowsForBooking(long bookingId) {
		return db.grabQuickie(em -> ((Number) em.createNativeQuery(
			"SELECT count(*) FROM payment_ledger WHERE booking_id = :booking_id"
		).setParameter("booking_id", bookingId).getSingleResult()).longValue());
	}

	private List<PaymentLedgerEntry> findRefundRowsForBooking(long bookingId) {
		return db.grabQuickie(em -> {
			var query = em.createQuery(
				"SELECT p FROM PaymentLedgerEntity p WHERE p.bookingId = :booking_id AND p.entryType = :type",
				dev.busbooking.impl.entities.durable.PaymentLedgerEntity.class
			);
			query.setParameter("booking_id", bookingId);
			query.setParameter("type", LedgerEntryType.REFUND_OUT);
			List<PaymentLedgerEntry> result = new ArrayList<>();
			for (var entity : query.getResultList()) {
				result.add(entity.toModel());
			}
			return result;
		});
	}

	private static String extractTxnId(String paymentUrl) {
		return paymentUrl.substring(paymentUrl.lastIndexOf('/') + 1);
	}

	private static <T> List<T> runConcurrently(int threads, IntFunction<T> action) throws Exception {
		CountDownLatch ready = new CountDownLatch(threads);
		CountDownLatch start = new CountDownLatch(1);
		ExecutorService pool = Executors.newFixedThreadPool(threads);
		try {
			List<Future<T>> futures = new ArrayList<>(threads);
			for (int i = 0; i < threads; i++) {
				int index = i;
				Callable<T> callable = () -> {
					ready.countDown();
					if (!start.await(10, TimeUnit.SECONDS)) {
						throw new AssertionError("Concurrent test start barrier timed out");
					}
					return action.apply(index);
				};
				futures.add(pool.submit(callable));
			}
			assertTrue(ready.await(10, TimeUnit.SECONDS));
			start.countDown();
			List<T> results = new ArrayList<>(threads);
			for (Future<T> future : futures) {
				results.add(future.get(20, TimeUnit.SECONDS));
			}
			return results;
		} finally {
			pool.shutdownNow();
			assertTrue(pool.awaitTermination(10, TimeUnit.SECONDS));
		}
	}
}
