package dev.busbooking.impl.services;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import dev.busbooking.domain.consts.ActiveStatus;
import dev.busbooking.domain.consts.BookingStatus;
import dev.busbooking.domain.consts.SeatsType;
import dev.busbooking.domain.consts.ServiceFailure;
import dev.busbooking.domain.consts.TripStatus;
import dev.busbooking.domain.consts.VehicleStatus;
import dev.busbooking.domain.entities.Booking;
import dev.busbooking.domain.entities.Route;
import dev.busbooking.domain.entities.SeatSet;
import dev.busbooking.domain.entities.Trip;
import dev.busbooking.domain.entities.TripPublicView;
import dev.busbooking.domain.entities.Vehicle;
import dev.busbooking.domain.services.ServiceException;
import dev.busbooking.support.InMemoryPaymentLedgerRepository;
import dev.busbooking.support.InMemoryRouteRepository;
import dev.busbooking.support.InMemoryTripPublicViewRepository;
import dev.busbooking.support.InMemoryTripRepository;
import dev.busbooking.support.InMemoryVehicleRepository;
import dev.busbooking.support.TestSettings;
import dev.busbooking.utils.QWordPtr;
import dev.busbooking.utils.Snowflake;

class TripServiceTest {
	private static final long HOUR_MS = 60 * 60_000L;

	private TestSettings settings;
	private InMemoryTripRepository trips;
	private InMemoryTripPublicViewRepository tripViews;
	private InMemoryRouteRepository routes;
	private InMemoryVehicleRepository vehicles;
	private InMemoryPaymentLedgerRepository ledger;
	private TripService service;

	@BeforeAll
	static void configureSnowflake() {
		Snowflake.configureGlobal(new Snowflake(0));
	}

	@BeforeEach
	void setUp() {
		settings = new TestSettings();
		trips = new InMemoryTripRepository();
		tripViews = new InMemoryTripPublicViewRepository();
		routes = new InMemoryRouteRepository();
		vehicles = new InMemoryVehicleRepository();
		ledger = new InMemoryPaymentLedgerRepository();

		routes.seed(new Route(10L, 1L, 2L, 120, ActiveStatus.ACTIVE));
		routes.seed(new Route(11L, 2L, 3L, 180, ActiveStatus.ACTIVE));
		routes.seed(new Route(12L, 1L, 3L, 240, ActiveStatus.INACTIVE));

		vehicles.seed(new Vehicle(20L, 1L, "51B 100.01", "Coach", 40, List.of(), VehicleStatus.ACTIVE, 1_000L));
		vehicles.seed(new Vehicle(21L, 1L, "51B 100.02", "Sleeper", 4, List.of("A1", "A2", "B1", "B2"), VehicleStatus.ACTIVE, 1_000L));
		vehicles.seed(new Vehicle(22L, 1L, "51B 100.03", "Sleeper", 6, List.of("A1", "A2", "B1", "B2", "C1", "C2"), VehicleStatus.ACTIVE, 1_000L));
		vehicles.seed(new Vehicle(23L, 1L, "51B 100.04", "Mini", 3, List.of("X1", "X2", "X3"), VehicleStatus.ACTIVE, 1_000L));
		vehicles.seed(new Vehicle(24L, 1L, "51B 100.05", "MiniOpen", 10, List.of(), VehicleStatus.ACTIVE, 1_000L));
		vehicles.seed(new Vehicle(25L, 1L, "51B 100.06", "Coach", 40, List.of(), VehicleStatus.INACTIVE, 1_000L));
		vehicles.seed(new Vehicle(26L, 1L, "51B 100.07", "Coach", 40, List.of(), VehicleStatus.MAINTENANCE, 1_000L));

		service = new TripService(settings, trips, tripViews, routes, vehicles, ledger);
	}

	@Test
	void getPublicSearchPublicAndGetDelegateToRepositories() {
		long now = System.currentTimeMillis();
		Trip t1 = trips.seed(scheduledOpenTrip(100L, 10L, 20L, now + 2 * HOUR_MS, 40, 0));
		TripPublicView view = tripViews.seed(new TripPublicView(t1, "Ha Noi", "Da Nang", 120, "Coach", 40, "Futa"));
		tripViews.setSearchResultIds(List.of(100L));

		assertEquals(view, service.getPublic(100L));
		assertEquals(List.of(view), service.searchPublic(new QWordPtr(), 1L, 2L, now, now + 5 * HOUR_MS, 0L, 0L));
		assertEquals(t1, service.get(100L));
		assertEquals(ServiceFailure.NOT_FOUND, assertThrows(ServiceException.class, () -> service.getPublic(999L)).failure);
		assertEquals(ServiceFailure.NOT_FOUND, assertThrows(ServiceException.class, () -> service.get(999L)).failure);
	}

	@Test
	void createSupportsOpenSeatingAndAssignedSeatingWithMaskedSeats() {
		long now = System.currentTimeMillis();
		long dep = now + 3 * HOUR_MS;
		long arr = dep + 2 * HOUR_MS;

		Trip defaultOpen = service.create(10L, 20L, dep, arr, 0L, null, null, null, null);
		assertTrue(defaultOpen.id() > 0);
		assertEquals(SeatsType.OPEN_SEATING, defaultOpen.seatsType());
		assertEquals(TripStatus.SCHEDULED, defaultOpen.status());
		assertEquals(40, defaultOpen.totalSeats());
		assertEquals(settings.defaultBookingCutoffMinutes, defaultOpen.bookingCutoffMinutes());

		Trip assigned = service.create(10L, 21L, dep, arr, 200_000L, SeatsType.ASSIGNED_SEATING, null, List.of(" a2 "), 30);
		assertEquals(SeatsType.ASSIGNED_SEATING, assigned.seatsType());
		assertEquals(3, assigned.totalSeats());
		assertEquals(List.of("A1", "B1", "B2"), assigned.assignedSeatNames());
		assertEquals(SeatSet.EMPTY, assigned.assignedSeatingBooked());
		assertEquals(30, assigned.bookingCutoffMinutes());
	}

	@Test
	void createRejectsInvalidSchedulePriceAndCutoffWithoutSideEffects() {
		long now = System.currentTimeMillis();
		long futureDep = now + 2 * HOUR_MS;
		long futureArr = futureDep + HOUR_MS;

		assertEquals(ServiceFailure.VALIDATION_ERROR, assertThrows(ServiceException.class, () -> service.create(10L, 20L, null, futureArr, 100_000L, SeatsType.OPEN_SEATING, null, null, null)).failure);
		assertEquals(ServiceFailure.VALIDATION_ERROR, assertThrows(ServiceException.class, () -> service.create(10L, 20L, futureDep, null, 100_000L, SeatsType.OPEN_SEATING, null, null, null)).failure);
		assertEquals(ServiceFailure.VALIDATION_ERROR, assertThrows(ServiceException.class, () -> service.create(10L, 20L, now - 1_000L, futureArr, 100_000L, SeatsType.OPEN_SEATING, null, null, null)).failure);
		assertEquals(ServiceFailure.VALIDATION_ERROR, assertThrows(ServiceException.class, () -> service.create(10L, 20L, futureDep, futureDep, 100_000L, SeatsType.OPEN_SEATING, null, null, null)).failure);
		assertEquals(ServiceFailure.VALIDATION_ERROR, assertThrows(ServiceException.class, () -> service.create(10L, 20L, futureDep, futureDep - 1_000L, 100_000L, SeatsType.OPEN_SEATING, null, null, null)).failure);
		assertEquals(ServiceFailure.VALIDATION_ERROR, assertThrows(ServiceException.class, () -> service.create(10L, 20L, futureDep, futureArr, null, SeatsType.OPEN_SEATING, null, null, null)).failure);
		assertEquals(ServiceFailure.VALIDATION_ERROR, assertThrows(ServiceException.class, () -> service.create(10L, 20L, futureDep, futureArr, -1L, SeatsType.OPEN_SEATING, null, null, null)).failure);

		for (int badCutoff : new int[] { -1, 0, 9, 1_441 }) {
			ServiceException ex = assertThrows(
				ServiceException.class,
				() -> service.create(10L, 20L, futureDep, futureArr, 100_000L, SeatsType.OPEN_SEATING, null, null, badCutoff)
			);
			assertEquals(ServiceFailure.VALIDATION_ERROR, ex.failure);
		}

		assertEquals(0, trips.createCount());
	}

	@Test
	void createRejectsMissingOrInactiveRouteAndVehicleWithoutSideEffects() {
		long dep = System.currentTimeMillis() + 2 * HOUR_MS;
		long arr = dep + HOUR_MS;

		assertEquals(ServiceFailure.NOT_FOUND, assertThrows(ServiceException.class, () -> service.create(999L, 20L, dep, arr, 100_000L, SeatsType.OPEN_SEATING, null, null, null)).failure);
		assertEquals(ServiceFailure.CONFLICT, assertThrows(ServiceException.class, () -> service.create(12L, 20L, dep, arr, 100_000L, SeatsType.OPEN_SEATING, null, null, null)).failure);
		assertEquals(ServiceFailure.NOT_FOUND, assertThrows(ServiceException.class, () -> service.create(10L, 999L, dep, arr, 100_000L, SeatsType.OPEN_SEATING, null, null, null)).failure);
		assertEquals(ServiceFailure.CONFLICT, assertThrows(ServiceException.class, () -> service.create(10L, 25L, dep, arr, 100_000L, SeatsType.OPEN_SEATING, null, null, null)).failure);
		assertEquals(ServiceFailure.CONFLICT, assertThrows(ServiceException.class, () -> service.create(10L, 26L, dep, arr, 100_000L, SeatsType.OPEN_SEATING, null, null, null)).failure);

		assertEquals(0, trips.createCount());
	}

	@Test
	void createRejectsAssignedSeatingWithoutLayoutInvalidMasksAndInvalidOpenSeatCount() {
		long dep = System.currentTimeMillis() + 2 * HOUR_MS;
		long arr = dep + HOUR_MS;

		assertEquals(ServiceFailure.CONFLICT, assertThrows(ServiceException.class, () -> service.create(10L, 20L, dep, arr, 100_000L, SeatsType.ASSIGNED_SEATING, null, null, null)).failure);
		assertEquals(ServiceFailure.VALIDATION_ERROR, assertThrows(ServiceException.class, () -> service.create(10L, 21L, dep, arr, 100_000L, SeatsType.ASSIGNED_SEATING, null, List.of("Z9"), null)).failure);
		assertEquals(ServiceFailure.VALIDATION_ERROR, assertThrows(ServiceException.class, () -> service.create(10L, 21L, dep, arr, 100_000L, SeatsType.ASSIGNED_SEATING, null, List.of("A1", "a1"), null)).failure);
		assertEquals(ServiceFailure.VALIDATION_ERROR, assertThrows(ServiceException.class, () -> service.create(10L, 21L, dep, arr, 100_000L, SeatsType.ASSIGNED_SEATING, null, List.of("   "), null)).failure);
		assertEquals(ServiceFailure.VALIDATION_ERROR, assertThrows(ServiceException.class, () -> service.create(10L, 21L, dep, arr, 100_000L, SeatsType.ASSIGNED_SEATING, null, List.of("A1", "A2", "B1", "B2"), null)).failure);
		assertEquals(ServiceFailure.VALIDATION_ERROR, assertThrows(ServiceException.class, () -> service.create(10L, 20L, dep, arr, 100_000L, SeatsType.OPEN_SEATING, 0, null, null)).failure);
		assertEquals(ServiceFailure.VALIDATION_ERROR, assertThrows(ServiceException.class, () -> service.create(10L, 20L, dep, arr, 100_000L, SeatsType.OPEN_SEATING, 41, null, null)).failure);

		assertEquals(0, trips.createCount());
	}

	@Test
	void updateSucceedsForScheduledFutureTripIncludingAssignedVehicleSwap() {
		long now = System.currentTimeMillis();
		long dep = now + 3 * HOUR_MS;
		long arr = dep + 2 * HOUR_MS;

		trips.seed(scheduledOpenTrip(100L, 10L, 20L, dep, 30, 5));
		Trip updatedOpen = service.update(100L, 11L, 20L, dep + HOUR_MS, arr + HOUR_MS, 250_000L, SeatsType.OPEN_SEATING, 25, null, 15);
		assertEquals(11L, updatedOpen.routeId());
		assertEquals(250_000L, updatedOpen.price());
		assertEquals(25, updatedOpen.totalSeats());

		trips.seed(scheduledAssignedTrip(101L, 10L, 21L, dep, List.of("A1", "A2", "B1", "B2"), SeatSet.of(0)));
		Trip swappedAssigned = service.update(101L, 10L, 22L, dep + HOUR_MS, arr + HOUR_MS, 300_000L, null, null, List.of("C2"), null);
		assertEquals(22L, swappedAssigned.vehicleId());
		assertEquals(5, swappedAssigned.totalSeats());
		assertEquals(List.of("A1", "A2", "B1", "B2", "C1"), swappedAssigned.assignedSeatNames());
	}

	@Test
	void updateRejectsInvalidStateDepartedFrozenFieldsShrunkSeatsAndRaceConflict() {
		long now = System.currentTimeMillis();
		long dep = now + 3 * HOUR_MS;
		long arr = dep + 2 * HOUR_MS;

		Trip scheduledOpen = trips.seed(scheduledOpenTrip(100L, 10L, 20L, dep, 30, 5));
		Trip scheduledAssigned = trips.seed(scheduledAssignedTrip(101L, 10L, 21L, dep, List.of("A1", "A2", "B1", "B2"), SeatSet.of(0)));
		trips.seed(tripWithStatus(102L, TripStatus.IN_PROGRESS, dep));
		trips.seed(tripWithStatus(103L, TripStatus.COMPLETED, dep));
		trips.seed(tripWithStatus(104L, TripStatus.CANCELLED, dep));
		trips.seed(scheduledOpenTrip(105L, 10L, 20L, now - 60_000L, 30, 0));

		assertEquals(ServiceFailure.NOT_FOUND, assertThrows(ServiceException.class, () -> service.update(999L, 10L, 20L, dep, arr, 100_000L, null, null, null, null)).failure);
		for (long nonEditableId : new long[] { 102L, 103L, 104L, 105L }) {
			ServiceException ex = assertThrows(ServiceException.class, () -> service.update(nonEditableId, 10L, 20L, dep, arr, 100_000L, null, null, null, null));
			assertEquals(ServiceFailure.TRIP_CONFLICT, ex.failure);
		}
		assertEquals(ServiceFailure.TRIP_CONFLICT, assertThrows(ServiceException.class, () -> service.update(100L, 10L, 20L, dep, arr, 100_000L, SeatsType.ASSIGNED_SEATING, null, null, null)).failure);
		assertEquals(ServiceFailure.TRIP_CONFLICT, assertThrows(ServiceException.class, () -> service.update(100L, 10L, 20L, dep, arr, 100_000L, null, null, null, 20)).failure);
		assertEquals(ServiceFailure.TRIP_CONFLICT, assertThrows(ServiceException.class, () -> service.update(101L, 10L, 23L, dep, arr, 100_000L, null, null, null, null)).failure);
		assertEquals(ServiceFailure.VALIDATION_ERROR, assertThrows(ServiceException.class, () -> service.update(100L, 10L, 24L, dep, arr, 100_000L, null, null, null, null)).failure);

		assertEquals(0, trips.updateCount());
		assertEquals(scheduledOpen, trips.get(100L).orElseThrow());
		assertEquals(scheduledAssigned, trips.get(101L).orElseThrow());

		trips.setForceUpdateFalse(true);
		ServiceException raceEx = assertThrows(ServiceException.class, () -> service.update(100L, 10L, 20L, dep, arr, 150_000L, null, 10, null, null));
		assertEquals(ServiceFailure.TRIP_CONFLICT, raceEx.failure);
		assertEquals(scheduledOpen, trips.get(100L).orElseThrow());
	}

	@Test
	void cancelQueuesRefundsIsIdempotentWhenCancelledAndRejectsCompletedOrMissing() {
		long dep = System.currentTimeMillis() + 3 * HOUR_MS;
		trips.seed(scheduledOpenTrip(100L, 10L, 20L, dep, 30, 2));
		Booking paid1 = new Booking(501L, "BK-1", 1L, 100L, "A", "0901234567", 100_000L, SeatSet.EMPTY, 1, 100_000L, BookingStatus.CONFIRMED, 10L, 20L, 0L);
		Booking paid2 = new Booking(502L, "BK-2", 2L, 100L, "B", "0901234568", 100_000L, SeatSet.EMPTY, 1, 100_000L, BookingStatus.CONFIRMED, 10L, 20L, 0L);
		trips.setPaidBookings(100L, List.of(paid1, paid2));
		trips.seed(tripWithStatus(103L, TripStatus.COMPLETED, dep));

		Trip cancelled = service.cancel(100L);
		assertEquals(TripStatus.CANCELLED, cancelled.status());
		assertEquals(1, ledger.queueRefundCalls());
		assertEquals(List.of(paid1, paid2), ledger.queuedRefundBookings());

		Trip secondCancel = service.cancel(100L);
		assertEquals(TripStatus.CANCELLED, secondCancel.status());
		assertEquals(1, ledger.queueRefundCalls());

		assertEquals(ServiceFailure.TRIP_CONFLICT, assertThrows(ServiceException.class, () -> service.cancel(103L)).failure);
		assertEquals(ServiceFailure.NOT_FOUND, assertThrows(ServiceException.class, () -> service.cancel(999L)).failure);
	}

	@Test
	void advanceTripStatusesMovesDepartedAndBufferedArrivedTrips() {
		long now = System.currentTimeMillis();
		trips.seed(new Trip(1L, 10L, 20L, now - 5 * 60_000L, now + 2 * HOUR_MS, 100_000L, SeatsType.OPEN_SEATING, TripStatus.SCHEDULED, now - HOUR_MS, 15, 40, List.of(), 0, SeatSet.EMPTY));
		trips.seed(new Trip(2L, 10L, 20L, now - 10 * 60_000L, now + HOUR_MS, 100_000L, SeatsType.OPEN_SEATING, TripStatus.SCHEDULED, now - HOUR_MS, 15, 40, List.of(), 0, SeatSet.EMPTY));
		trips.seed(new Trip(3L, 10L, 20L, now + HOUR_MS, now + 3 * HOUR_MS, 100_000L, SeatsType.OPEN_SEATING, TripStatus.SCHEDULED, now - HOUR_MS, 15, 40, List.of(), 0, SeatSet.EMPTY));
		trips.seed(new Trip(4L, 10L, 20L, now - 4 * HOUR_MS, now - 90 * 60_000L, 100_000L, SeatsType.OPEN_SEATING, TripStatus.IN_PROGRESS, now - 5 * HOUR_MS, 15, 40, List.of(), 0, SeatSet.EMPTY));
		trips.seed(new Trip(5L, 10L, 20L, now - 2 * HOUR_MS, now - 30 * 60_000L, 100_000L, SeatsType.OPEN_SEATING, TripStatus.IN_PROGRESS, now - 3 * HOUR_MS, 15, 40, List.of(), 0, SeatSet.EMPTY));

		int[] moved = service.advanceTripStatuses();

		assertArrayEquals(new int[] { 2, 1 }, moved);
		assertEquals(60 * 60_000L, trips.lastCompletionBufferMs());
		assertEquals(TripStatus.IN_PROGRESS, trips.get(1L).orElseThrow().status());
		assertEquals(TripStatus.IN_PROGRESS, trips.get(2L).orElseThrow().status());
		assertEquals(TripStatus.SCHEDULED, trips.get(3L).orElseThrow().status());
		assertEquals(TripStatus.COMPLETED, trips.get(4L).orElseThrow().status());
		assertEquals(TripStatus.IN_PROGRESS, trips.get(5L).orElseThrow().status());
	}

	private static Trip scheduledOpenTrip(long id, long routeId, long vehicleId, long dep, int totalSeats, int booked) {
		return new Trip(id, routeId, vehicleId, dep, dep + 2 * HOUR_MS, 150_000L, SeatsType.OPEN_SEATING, TripStatus.SCHEDULED, dep - 5 * HOUR_MS, 15, totalSeats, List.of(), booked, SeatSet.EMPTY);
	}

	private static Trip scheduledAssignedTrip(long id, long routeId, long vehicleId, long dep, List<String> names, SeatSet booked) {
		return new Trip(id, routeId, vehicleId, dep, dep + 2 * HOUR_MS, 200_000L, SeatsType.ASSIGNED_SEATING, TripStatus.SCHEDULED, dep - 5 * HOUR_MS, 15, names.size(), names, 0, booked);
	}

	private static Trip tripWithStatus(long id, TripStatus status, long dep) {
		return new Trip(id, 10L, 20L, dep, dep + 2 * HOUR_MS, 150_000L, SeatsType.OPEN_SEATING, status, dep - 5 * HOUR_MS, 15, 40, List.of(), 0, SeatSet.EMPTY);
	}
}
