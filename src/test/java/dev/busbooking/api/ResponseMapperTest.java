package dev.busbooking.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import dev.busbooking.api.dto.ResponseMapper;
import dev.busbooking.api.dto.outbound.BookingHistoryResponse;
import dev.busbooking.api.dto.outbound.BookingResponse;
import dev.busbooking.api.dto.outbound.LocationResponse;
import dev.busbooking.api.dto.outbound.OperatorResponse;
import dev.busbooking.api.dto.outbound.RouteResponse;
import dev.busbooking.api.dto.outbound.TripResponse;
import dev.busbooking.api.dto.outbound.UserResponse;
import dev.busbooking.api.dto.outbound.VehicleResponse;
import dev.busbooking.domain.consts.ActiveStatus;
import dev.busbooking.domain.consts.BookingStatus;
import dev.busbooking.domain.consts.SeatsType;
import dev.busbooking.domain.consts.TripStatus;
import dev.busbooking.domain.consts.UserRole;
import dev.busbooking.domain.consts.VehicleStatus;
import dev.busbooking.domain.entities.Booking;
import dev.busbooking.domain.entities.Location;
import dev.busbooking.domain.entities.Operator;
import dev.busbooking.domain.entities.Route;
import dev.busbooking.domain.entities.SeatSet;
import dev.busbooking.domain.entities.Trip;
import dev.busbooking.domain.entities.TripPublicView;
import dev.busbooking.domain.entities.User;
import dev.busbooking.domain.entities.Vehicle;
import dev.busbooking.domain.services.ILocationService;
import dev.busbooking.domain.services.IOperatorService;
import dev.busbooking.domain.services.ITripService;
import dev.busbooking.utils.DWordPtr;

class ResponseMapperTest {
	private static final long SAMPLE_TIME = Instant.parse("2026-12-31T01:30:00Z").toEpochMilli();

	@Test
	void staticMappersConvertUserLocationOperatorAndTrips() {
		User user = new User(10L, "Alice", "alice@example.com", "secret", "0901234567", UserRole.ADMIN, ActiveStatus.ACTIVE, true, SAMPLE_TIME, SAMPLE_TIME);
		UserResponse userDto = ResponseMapper.user(user);
		assertEquals("10", userDto.id());
		assertEquals("Alice", userDto.fullName());
		assertEquals("alice@example.com", userDto.email());
		assertEquals("0901234567", userDto.phone());
		assertEquals(UserRole.ADMIN, userDto.role());
		assertTrue(userDto.emailVerified());

		Location location = new Location(20L, "My Dinh", "Ha Noi", "20 Pham Hung");
		LocationResponse locDto = ResponseMapper.location(location);
		assertEquals(new LocationResponse("20", "My Dinh", "Ha Noi", "20 Pham Hung"), locDto);

		Operator op = new Operator(30L, "Futa", "80 THD", "0901234567", "futa@example.com", ActiveStatus.ACTIVE, SAMPLE_TIME);
		OperatorResponse opDto = ResponseMapper.operator(op);
		assertEquals("30", opDto.id());
		assertEquals("2026-12-31T08:30:00", opDto.createdAt());

		Operator zeroTimeOp = new Operator(31L, "NoTime", "Addr", "0901234567", "nt@example.com", ActiveStatus.ACTIVE, 0L);
		assertNull(ResponseMapper.operator(zeroTimeOp).createdAt());

		Trip assignedTrip = new Trip(100L, 1L, 2L, SAMPLE_TIME, SAMPLE_TIME + 7_200_000L, 200_000L, SeatsType.ASSIGNED_SEATING, TripStatus.SCHEDULED, SAMPLE_TIME, 15, 3, List.of("A1", "A2", "B1"), 0, SeatSet.of(0, 2));
		TripPublicView assignedView = new TripPublicView(assignedTrip, "Ha Noi", "Da Nang", 720, "Sleeper", 3, "Futa");
		TripResponse assignedDto = ResponseMapper.trip(assignedView);
		assertEquals("100", assignedDto.id());
		assertEquals(1, assignedDto.availableSeats());
		assertEquals(List.of("A1", "A2", "B1"), assignedDto.assignedSeatNames());
		assertEquals(List.of("A1", "B1"), assignedDto.bookedSeatNames());
		assertEquals("Ha Noi", assignedDto.route().origin());
		assertEquals("Futa", assignedDto.vehicle().operatorName());

		Trip openTrip = new Trip(101L, 1L, 3L, SAMPLE_TIME, SAMPLE_TIME + 7_200_000L, 150_000L, SeatsType.OPEN_SEATING, TripStatus.SCHEDULED, SAMPLE_TIME, 15, 40, List.of("A1", "A2"), 12, SeatSet.of(0));
		TripPublicView openView = new TripPublicView(openTrip, "Ha Noi", "Hai Phong", 120, "Coach", 40, "Hai Au");
		TripResponse openDto = ResponseMapper.trip(openView);
		assertEquals(28, openDto.availableSeats());
		assertEquals(List.of(), openDto.assignedSeatNames());
		assertEquals(List.of(), openDto.bookedSeatNames());
	}

	@Test
	void routeAndVehicleMappersResolveRelatedEntities() {
		StubLocationService locations = new StubLocationService(Map.of(
			1L, new Location(1L, "Ha Noi", "Ha Noi", "20 Pham Hung"),
			2L, new Location(2L, "Da Nang", "Da Nang", "185 Ton Duc Thang")
		));
		StubOperatorService operators = new StubOperatorService(Map.of(
			10L, new Operator(10L, "Futa", "Addr", "0901234567", "futa@example.com", ActiveStatus.ACTIVE, SAMPLE_TIME)
		));
		ResponseMapper mapper = new ResponseMapper(locations, operators, new StubTripService(Map.of(), Map.of()));

		RouteResponse routeDto = mapper.route(new Route(50L, 1L, 2L, 720, ActiveStatus.ACTIVE));
		assertEquals("50", routeDto.id());
		assertEquals("Ha Noi", routeDto.origin().name());
		assertEquals("Da Nang", routeDto.destination().name());
		assertEquals(720, routeDto.estimatedDurationMinutes());

		VehicleResponse vehicleDto = mapper.vehicle(new Vehicle(60L, 10L, "51B 123.45", "Sleeper", 2, List.of("A1", "A2"), VehicleStatus.ACTIVE, SAMPLE_TIME));
		assertEquals("60", vehicleDto.id());
		assertEquals("10", vehicleDto.operator().id());
		assertEquals("Futa", vehicleDto.operator().name());
		assertEquals(List.of("A1", "A2"), vehicleDto.seatLabels());
		assertEquals("2026-12-31T08:30:00", vehicleDto.createdAt());
	}

	@Test
	void bookingAndBookingsMapSeatsAndCacheTripLookupsPerCall() {
		Trip assignedTrip = new Trip(100L, 1L, 2L, SAMPLE_TIME, SAMPLE_TIME + 7_200_000L, 200_000L, SeatsType.ASSIGNED_SEATING, TripStatus.SCHEDULED, SAMPLE_TIME, 15, 3, List.of("A1", "A2", "B1"), 0, SeatSet.EMPTY);
		Trip openTrip = new Trip(200L, 1L, 3L, SAMPLE_TIME, SAMPLE_TIME + 7_200_000L, 150_000L, SeatsType.OPEN_SEATING, TripStatus.SCHEDULED, SAMPLE_TIME, 15, 40, List.of(), 0, SeatSet.EMPTY);
		StubTripService trips = new StubTripService(Map.of(100L, assignedTrip, 200L, openTrip), Map.of());
		ResponseMapper mapper = new ResponseMapper(new StubLocationService(Map.of()), new StubOperatorService(Map.of()), trips);

		Booking b1 = new Booking(1L, "BK-1", 7L, 100L, "Alice", "0901234567", 200_000L, SeatSet.of(0, 2), 0, 400_000L, BookingStatus.PAYMENT_HOLDING, SAMPLE_TIME, 0L, 0L);
		Booking b2 = new Booking(2L, "BK-2", 8L, 100L, "Bob", "0901234568", 200_000L, SeatSet.of(1), 0, 200_000L, BookingStatus.CONFIRMED, SAMPLE_TIME, SAMPLE_TIME, 0L);
		Booking b3 = new Booking(3L, "BK-3", 9L, 200L, "Cara", "0901234569", 150_000L, SeatSet.EMPTY, 3, 450_000L, BookingStatus.CONFIRMED, SAMPLE_TIME, SAMPLE_TIME, 0L);

		BookingResponse single = mapper.booking(b1, "/pay/TXN-1");
		assertEquals(2, single.quantity());
		assertEquals(List.of("A1", "B1"), single.seats());
		assertEquals("/pay/TXN-1", single.paymentUrl());
		assertNull(single.bookedAt());
		assertEquals("2026-12-31T08:30:00", single.paymentStartTime());

		trips.resetCounts();
		List<BookingResponse> batch = mapper.bookings(List.of(b1, b2, b3));
		assertEquals(3, batch.size());
		assertEquals(2, trips.getCalls);
		assertNull(batch.get(0).paymentUrl());
		assertEquals(List.of("A1", "B1"), batch.get(0).seats());
		assertEquals(List.of("A2"), batch.get(1).seats());
		assertEquals(3, batch.get(2).quantity());
		assertEquals(List.of(), batch.get(2).seats());
	}

	@Test
	void historyBatchesPublicViewLookupsAndFallsBackToTripGetWhenMissing() {
		Trip assignedTrip = new Trip(100L, 1L, 2L, SAMPLE_TIME, SAMPLE_TIME + 7_200_000L, 200_000L, SeatsType.ASSIGNED_SEATING, TripStatus.SCHEDULED, SAMPLE_TIME, 15, 3, List.of("A1", "A2", "B1"), 0, SeatSet.EMPTY);
		Trip openTrip = new Trip(200L, 1L, 3L, SAMPLE_TIME, SAMPLE_TIME + 7_200_000L, 150_000L, SeatsType.OPEN_SEATING, TripStatus.SCHEDULED, SAMPLE_TIME, 15, 40, List.of(), 0, SeatSet.EMPTY);
		TripPublicView assignedView = new TripPublicView(assignedTrip, "Ha Noi", "Da Nang", 720, "Sleeper", 3, "Futa");
		StubTripService trips = new StubTripService(Map.of(100L, assignedTrip, 200L, openTrip), Map.of(100L, assignedView));
		ResponseMapper mapper = new ResponseMapper(new StubLocationService(Map.of()), new StubOperatorService(Map.of()), trips);

		Booking b1 = new Booking(1L, "BK-1", 7L, 100L, "Alice", "0901234567", 200_000L, SeatSet.of(0, 2), 0, 400_000L, BookingStatus.CONFIRMED, SAMPLE_TIME, SAMPLE_TIME, 0L);
		Booking b2 = new Booking(2L, "BK-2", 7L, 100L, "Alice", "0901234567", 200_000L, SeatSet.of(1), 0, 200_000L, BookingStatus.CONFIRMED, SAMPLE_TIME, SAMPLE_TIME, 0L);
		Booking b3 = new Booking(3L, "BK-3", 7L, 200L, "Alice", "0901234567", 150_000L, SeatSet.EMPTY, 3, 450_000L, BookingStatus.CONFIRMED, SAMPLE_TIME, SAMPLE_TIME, 0L);

		List<BookingHistoryResponse> history = mapper.history(List.of(b1, b2, b3));

		assertEquals(1, trips.getPublicManyCalls);
		assertEquals(1, trips.getCalls);
		assertEquals(List.of(200L), trips.fetchedIds);
		assertEquals(3, history.size());
		assertEquals(2, history.get(0).quantity());
		assertEquals(List.of("A1", "B1"), history.get(0).seats());
		assertEquals(1, history.get(1).quantity());
		assertEquals(List.of("A2"), history.get(1).seats());
		assertEquals(3, history.get(2).quantity());
		assertEquals(List.of(), history.get(2).seats());
	}

	private static class StubLocationService implements ILocationService {
		private final Map<Long, Location> data;

		StubLocationService(Map<Long, Location> data) {
			this.data = new HashMap<>(data);
		}

		@Override public Location get(long locationId) { return data.get(locationId); }
		@Override public List<Location> search(String searchText) { return List.of(); }
		@Override public Location create(String name, String province, String address) { throw new UnsupportedOperationException(); }
		@Override public Location update(long locationId, String name, String province, String address) { throw new UnsupportedOperationException(); }
	}

	private static class StubOperatorService implements IOperatorService {
		private final Map<Long, Operator> data;

		StubOperatorService(Map<Long, Operator> data) {
			this.data = new HashMap<>(data);
		}

		@Override public Operator get(long operatorId) { return data.get(operatorId); }
		@Override public List<Operator> search(String searchText, ActiveStatus status) { return List.of(); }
		@Override public Operator create(String name, String address, String phone, String email) { throw new UnsupportedOperationException(); }
		@Override public Operator update(long operatorId, String name, String address, String phone, String email, ActiveStatus status) { throw new UnsupportedOperationException(); }
	}

	private static class StubTripService implements ITripService {
		private final Map<Long, Trip> trips;
		private final Map<Long, TripPublicView> views;
		int getCalls;
		int getPublicManyCalls;
		final List<Long> fetchedIds = new ArrayList<>();

		StubTripService(Map<Long, Trip> trips, Map<Long, TripPublicView> views) {
			this.trips = new HashMap<>(trips);
			this.views = new HashMap<>(views);
		}

		void resetCounts() {
			getCalls = 0;
			getPublicManyCalls = 0;
			fetchedIds.clear();
		}

		@Override
		public Trip get(long tripId) {
			getCalls++;
			fetchedIds.add(tripId);
			return trips.get(tripId);
		}

		@Override
		public List<TripPublicView> getPublicMany(List<Long> tripIds) {
			getPublicManyCalls++;
			List<TripPublicView> found = new ArrayList<>();
			for (Long tripId : tripIds) {
				TripPublicView view = views.get(tripId);
				if (view != null) {
					found.add(view);
				}
			}
			return found;
		}

		@Override public TripPublicView getPublic(long tripId) { return views.get(tripId); }
		@Override public List<TripPublicView> searchPublic(DWordPtr totalTrips, Long originId, Long destinationId, Long departureFrom, Long departureTo, Long pageIndex, Long pageSize) { return List.of(); }
		@Override public List<Trip> adminSearch(Long routeId, TripStatus status, Long departureFrom, Long departureTo) { return List.of(); }
		@Override public Trip create(long routeId, long vehicleId, Long departureTime, Long arrivalTime, Long price, SeatsType seatsType, Integer totalSeats, List<String> maskedSeatNames, Integer bookingCutoffMinutes) { throw new UnsupportedOperationException(); }
		@Override public Trip update(long tripId, long routeId, long vehicleId, Long departureTime, Long arrivalTime, Long price, SeatsType seatsType, Integer totalSeats, List<String> maskedSeatNames, Integer bookingCutoffMinutes) { throw new UnsupportedOperationException(); }
		@Override public Trip cancel(long tripId) { throw new UnsupportedOperationException(); }
		@Override public int[] advanceTripStatuses() { return new int[] { 0, 0 }; }
	}
}
