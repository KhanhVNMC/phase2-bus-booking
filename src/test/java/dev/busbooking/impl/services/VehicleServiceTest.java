package dev.busbooking.impl.services;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import dev.busbooking.domain.consts.ActiveStatus;
import dev.busbooking.domain.consts.ServiceFailure;
import dev.busbooking.domain.consts.VehicleStatus;
import dev.busbooking.domain.entities.Operator;
import dev.busbooking.domain.entities.Vehicle;
import dev.busbooking.domain.services.ServiceException;
import dev.busbooking.support.InMemoryOperatorRepository;
import dev.busbooking.support.InMemoryVehicleRepository;
import dev.busbooking.utils.Snowflake;

class VehicleServiceTest {
	private InMemoryVehicleRepository vehicles;
	private InMemoryOperatorRepository operators;
	private VehicleService service;

	@BeforeAll
	static void configureSnowflake() {
		Snowflake.configureGlobal(new Snowflake(0));
	}

	@BeforeEach
	void setUp() {
		vehicles = new InMemoryVehicleRepository();
		operators = new InMemoryOperatorRepository();
		operators.seed(new Operator(10L, "Phuong Trang", "Addr", "0901234567", "pt@example.com", ActiveStatus.ACTIVE, 1_000L));
		operators.seed(new Operator(11L, "Thanh Buoi", "Addr", "0901234568", "tb@example.com", ActiveStatus.ACTIVE, 1_000L));
		operators.seed(new Operator(20L, "Retired Bus", "Addr", "0901234569", "old@example.com", ActiveStatus.INACTIVE, 1_000L));
		service = new VehicleService(vehicles, operators);
	}

	@Test
	void getAndSearchDelegateToRepository() {
		Vehicle v1 = vehicles.seed(vehicle(1L, 10L, "51B 123.45", "Sleeper", 2, List.of("A1", "A2"), VehicleStatus.ACTIVE));
		vehicles.seed(vehicle(2L, 11L, "29B 999.99", "Limousine", 16, List.of(), VehicleStatus.MAINTENANCE));

		assertEquals(v1, service.get(1L));
		assertEquals(ServiceFailure.NOT_FOUND, assertThrows(ServiceException.class, () -> service.get(999L)).failure);

		assertEquals(2, service.search("   ", null, null).size());
		assertNull(vehicles.lastSearchText());

		List<Vehicle> matched = service.search("  51B  ", 10L, VehicleStatus.ACTIVE);
		assertEquals("51B", vehicles.lastSearchText());
		assertEquals(10L, vehicles.lastSearchOperatorId());
		assertEquals(VehicleStatus.ACTIVE, vehicles.lastSearchStatus());
		assertEquals(List.of(v1), matched);
	}

	@Test
	void createNormalizesPlateAndSupportsWithAndWithoutSeatLabels() {
		Vehicle openBus = service.create(10L, "  36b   123.45  ", "  Coach  ", 40, null);
		Vehicle assignedBus = service.create(10L, "  51b  678.90  ", "Sleeper", 2, List.of("  A1  ", " A2 "));

		assertTrue(openBus.id() > 0);
		assertEquals("36B 123.45", openBus.licensePlate());
		assertEquals("Coach", openBus.vehicleType());
		assertEquals(VehicleStatus.ACTIVE, openBus.status());
		assertFalse(openBus.hasSeatLayout());
		assertEquals(List.of(), openBus.seatLabels());

		assertEquals("51B 678.90", assignedBus.licensePlate());
		assertTrue(assignedBus.hasSeatLayout());
		assertEquals(List.of("A1", "A2"), assignedBus.seatLabels());
		assertEquals(2, vehicles.size());
	}

	@Test
	void createRejectsMissingOrInactiveOperatorAndDuplicateNormalizedPlateWithoutSideEffects() {
		vehicles.seed(vehicle(1L, 10L, "51B 123.45", "Coach", 40, List.of(), VehicleStatus.ACTIVE));

		assertEquals(ServiceFailure.NOT_FOUND, assertThrows(ServiceException.class, () -> service.create(999L, "51B 222.22", "Coach", 40, null)).failure);
		assertEquals(ServiceFailure.OPERATOR_INACTIVE, assertThrows(ServiceException.class, () -> service.create(20L, "51B 222.22", "Coach", 40, null)).failure);
		assertEquals(ServiceFailure.VEHICLE_ALREADY_EXISTS, assertThrows(ServiceException.class, () -> service.create(10L, "  51b   123.45 ", "Coach", 40, null)).failure);

		assertEquals(0, vehicles.createCount());
		assertEquals(1, vehicles.size());
	}

	@Test
	void createRejectsInvalidPlateTypeCapacityAndSeatLabelsWithoutSideEffects() {
		assertEquals(ServiceFailure.VALIDATION_ERROR, assertThrows(ServiceException.class, () -> service.create(10L, "   ", "Coach", 40, null)).failure);
		assertEquals(ServiceFailure.VALIDATION_ERROR, assertThrows(ServiceException.class, () -> service.create(10L, "51B\t123.45", "Coach", 40, null)).failure);
		assertEquals(ServiceFailure.VALIDATION_ERROR, assertThrows(ServiceException.class, () -> service.create(10L, "A".repeat(21), "Coach", 40, null)).failure);
		assertEquals(ServiceFailure.VALIDATION_ERROR, assertThrows(ServiceException.class, () -> service.create(10L, "51B 111.11", "   ", 40, null)).failure);
		assertEquals(ServiceFailure.VALIDATION_ERROR, assertThrows(ServiceException.class, () -> service.create(10L, "51B 111.11", "T".repeat(51), 40, null)).failure);

		for (Integer invalidCapacity : new Integer[] { null, 0, -5, 129 }) {
			ServiceException ex = assertThrows(ServiceException.class, () -> service.create(10L, "51B 111.11", "Coach", invalidCapacity, null));
			assertEquals(ServiceFailure.VALIDATION_ERROR, ex.failure);
		}

		assertEquals(ServiceFailure.VALIDATION_ERROR, assertThrows(ServiceException.class, () -> service.create(10L, "51B 111.11", "Sleeper", 2, List.of("A1"))).failure);
		assertEquals(ServiceFailure.VALIDATION_ERROR, assertThrows(ServiceException.class, () -> service.create(10L, "51B 111.11", "Sleeper", 2, List.of("A1", "   "))).failure);
		assertEquals(ServiceFailure.VALIDATION_ERROR, assertThrows(ServiceException.class, () -> service.create(10L, "51B 111.11", "Sleeper", 2, List.of("A1", "S".repeat(33)))).failure);
		assertEquals(ServiceFailure.VALIDATION_ERROR, assertThrows(ServiceException.class, () -> service.create(10L, "51B 111.11", "Sleeper", 2, List.of("A1", "a1"))).failure);

		assertEquals(0, vehicles.createCount());
		assertEquals(0, vehicles.size());
	}

	@Test
	void updateAllowsChangingStatusAndSwitchingOperatorWhenNotOnDuty() {
		vehicles.seed(vehicle(1L, 10L, "51B 123.45", "Sleeper", 2, List.of("A1", "A2"), VehicleStatus.ACTIVE));
		vehicles.seed(vehicle(2L, 20L, "51B 999.99", "Coach", 40, List.of(), VehicleStatus.MAINTENANCE));

		Vehicle switched = service.update(1L, 11L, " 51b  123.45 ", "Sleeper", 2, List.of(" A1 ", " A2 "), VehicleStatus.MAINTENANCE);
		assertEquals(11L, switched.operatorId());
		assertEquals(VehicleStatus.MAINTENANCE, switched.status());
		assertEquals(List.of("A1", "A2"), switched.seatLabels());

		Vehicle keptLayoutWithNull = service.update(1L, 11L, "51B 123.45", "Sleeper", 2, null, VehicleStatus.ACTIVE);
		assertEquals(VehicleStatus.ACTIVE, keptLayoutWithNull.status());
		assertEquals(List.of("A1", "A2"), keptLayoutWithNull.seatLabels());

		Vehicle retiredUnderInactiveOperator = service.update(2L, 20L, "51B 999.99", "Coach", 40, null, VehicleStatus.INACTIVE);
		assertEquals(VehicleStatus.INACTIVE, retiredUnderInactiveOperator.status());
	}

	@Test
	void updateRejectsMissingVehicleAndNullStatusWithoutSideEffects() {
		Vehicle seeded = vehicles.seed(vehicle(1L, 10L, "51B 123.45", "Sleeper", 2, List.of("A1", "A2"), VehicleStatus.ACTIVE));

		assertEquals(ServiceFailure.NOT_FOUND, assertThrows(ServiceException.class, () -> service.update(999L, 10L, "51B 123.45", "Sleeper", 2, null, VehicleStatus.ACTIVE)).failure);
		assertEquals(ServiceFailure.VALIDATION_ERROR, assertThrows(ServiceException.class, () -> service.update(1L, 10L, "51B 123.45", "Sleeper", 2, null, null)).failure);

		assertEquals(0, vehicles.updateCount());
		assertEquals(seeded, vehicles.get(1L).orElseThrow());
	}

	@Test
	void updateRejectsChangingImmutableIdentityFieldsWithoutSideEffects() {
		Vehicle seeded = vehicles.seed(vehicle(1L, 10L, "51B 123.45", "Sleeper", 2, List.of("A1", "A2"), VehicleStatus.ACTIVE));

		assertEquals(ServiceFailure.VEHICLE_IDENTITY_LOCKED, assertThrows(ServiceException.class, () -> service.update(1L, 10L, "51B 999.99", "Sleeper", 2, List.of("A1", "A2"), VehicleStatus.ACTIVE)).failure);
		assertEquals(ServiceFailure.VEHICLE_IDENTITY_LOCKED, assertThrows(ServiceException.class, () -> service.update(1L, 10L, "51B 123.45", "Limousine", 2, List.of("A1", "A2"), VehicleStatus.ACTIVE)).failure);
		assertEquals(ServiceFailure.VEHICLE_IDENTITY_LOCKED, assertThrows(ServiceException.class, () -> service.update(1L, 10L, "51B 123.45", "Sleeper", 4, List.of("A1", "A2"), VehicleStatus.ACTIVE)).failure);
		assertEquals(ServiceFailure.VEHICLE_IDENTITY_LOCKED, assertThrows(ServiceException.class, () -> service.update(1L, 10L, "51B 123.45", "Sleeper", null, List.of("A1", "A2"), VehicleStatus.ACTIVE)).failure);
		assertEquals(ServiceFailure.VEHICLE_IDENTITY_LOCKED, assertThrows(ServiceException.class, () -> service.update(1L, 10L, "51B 123.45", "Sleeper", 2, List.of("B1", "B2"), VehicleStatus.ACTIVE)).failure);
		assertEquals(ServiceFailure.VEHICLE_IDENTITY_LOCKED, assertThrows(ServiceException.class, () -> service.update(1L, 10L, "51B 123.45", "Sleeper", 2, List.of(), VehicleStatus.ACTIVE)).failure);

		assertEquals(0, vehicles.updateCount());
		assertEquals(seeded, vehicles.get(1L).orElseThrow());
	}

	@Test
	void updateRejectsOperatorChangeOrLeavingActiveWhenOnDutyWithoutSideEffects() {
		Vehicle seeded = vehicles.seed(vehicle(1L, 10L, "51B 123.45", "Sleeper", 2, List.of("A1", "A2"), VehicleStatus.ACTIVE));
		vehicles.setOnDuty(1L, true);

		assertEquals(ServiceFailure.VEHICLE_IN_USE, assertThrows(ServiceException.class, () -> service.update(1L, 11L, "51B 123.45", "Sleeper", 2, null, VehicleStatus.ACTIVE)).failure);
		assertEquals(ServiceFailure.VEHICLE_IN_USE, assertThrows(ServiceException.class, () -> service.update(1L, 10L, "51B 123.45", "Sleeper", 2, null, VehicleStatus.MAINTENANCE)).failure);
		assertEquals(ServiceFailure.VEHICLE_IN_USE, assertThrows(ServiceException.class, () -> service.update(1L, 10L, "51B 123.45", "Sleeper", 2, null, VehicleStatus.INACTIVE)).failure);

		assertEquals(0, vehicles.updateCount());
		assertEquals(seeded, vehicles.get(1L).orElseThrow());
	}

	@Test
	void updateRejectsInactiveOrMissingTargetOperatorWithoutSideEffects() {
		Vehicle active = vehicles.seed(vehicle(1L, 10L, "51B 123.45", "Coach", 40, List.of(), VehicleStatus.ACTIVE));
		Vehicle retired = vehicles.seed(vehicle(2L, 20L, "51B 888.88", "Coach", 40, List.of(), VehicleStatus.INACTIVE));

		assertEquals(ServiceFailure.OPERATOR_INACTIVE, assertThrows(ServiceException.class, () -> service.update(1L, 20L, "51B 123.45", "Coach", 40, null, VehicleStatus.INACTIVE)).failure);
		assertEquals(ServiceFailure.NOT_FOUND, assertThrows(ServiceException.class, () -> service.update(1L, 999L, "51B 123.45", "Coach", 40, null, VehicleStatus.ACTIVE)).failure);
		assertEquals(ServiceFailure.OPERATOR_INACTIVE, assertThrows(ServiceException.class, () -> service.update(2L, 20L, "51B 888.88", "Coach", 40, null, VehicleStatus.ACTIVE)).failure);
		assertEquals(ServiceFailure.OPERATOR_INACTIVE, assertThrows(ServiceException.class, () -> service.update(2L, 20L, "51B 888.88", "Coach", 40, null, VehicleStatus.MAINTENANCE)).failure);

		assertEquals(0, vehicles.updateCount());
		assertEquals(active, vehicles.get(1L).orElseThrow());
		assertEquals(retired, vehicles.get(2L).orElseThrow());
	}

	private static Vehicle vehicle(long id, long operatorId, String plate, String type, int capacity, List<String> labels, VehicleStatus status) {
		return new Vehicle(id, operatorId, plate, type, capacity, labels, status, 1_000L);
	}
}
