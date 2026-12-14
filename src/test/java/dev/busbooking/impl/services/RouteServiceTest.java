package dev.busbooking.impl.services;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import dev.busbooking.domain.consts.ActiveStatus;
import dev.busbooking.domain.consts.ServiceFailure;
import dev.busbooking.domain.entities.Location;
import dev.busbooking.domain.entities.Route;
import dev.busbooking.domain.services.ServiceException;
import dev.busbooking.support.InMemoryLocationRepository;
import dev.busbooking.support.InMemoryRouteRepository;
import dev.busbooking.utils.Snowflake;

class RouteServiceTest {
	private InMemoryRouteRepository routes;
	private InMemoryLocationRepository locations;
	private RouteService service;

	@BeforeAll
	static void configureSnowflake() {
		Snowflake.configureGlobal(new Snowflake(0));
	}

	@BeforeEach
	void setUp() {
		routes = new InMemoryRouteRepository();
		locations = new InMemoryLocationRepository();
		locations.seed(new Location(10L, "Ha Noi", "Ha Noi", "20 Pham Hung"));
		locations.seed(new Location(20L, "Da Nang", "Da Nang", "185 Ton Duc Thang"));
		locations.seed(new Location(30L, "TP HCM", "TP HCM", "292 Dinh Bo Linh"));
		service = new RouteService(routes, locations);
	}

	@Test
	void getAndSearchDelegateToRepository() {
		Route r1 = routes.seed(new Route(1L, 10L, 20L, 720, ActiveStatus.ACTIVE));
		routes.seed(new Route(2L, 20L, 30L, 900, ActiveStatus.INACTIVE));

		assertEquals(r1, service.get(1L));
		assertEquals(ServiceFailure.NOT_FOUND, assertThrows(ServiceException.class, () -> service.get(999L)).failure);
		assertEquals(2, service.search(null, null, null).size());
		assertEquals(List.of(r1), service.search(10L, 20L, ActiveStatus.ACTIVE));
	}

	@Test
	void createDefaultsToActiveAndAllowsReverseDirection() {
		Route forward = service.create(10L, 20L, 720);
		Route reverse = service.create(20L, 10L, 750);

		assertTrue(forward.id() > 0);
		assertEquals(ActiveStatus.ACTIVE, forward.status());
		assertEquals(720, forward.estimatedDurationMinutes());
		assertEquals(20L, reverse.originId());
		assertEquals(10L, reverse.destinationId());
		assertEquals(2, routes.size());
	}

	@Test
	void createRejectsSameEndpointsMissingLocationsAndInvalidDurationWithoutSideEffects() {
		assertEquals(ServiceFailure.VALIDATION_ERROR, assertThrows(ServiceException.class, () -> service.create(10L, 10L, 60)).failure);
		assertEquals(ServiceFailure.NOT_FOUND, assertThrows(ServiceException.class, () -> service.create(999L, 20L, 60)).failure);
		assertEquals(ServiceFailure.NOT_FOUND, assertThrows(ServiceException.class, () -> service.create(10L, 999L, 60)).failure);

		for (Integer invalidDuration : new Integer[] { null, 0, -10, 10_081 }) {
			ServiceException ex = assertThrows(ServiceException.class, () -> service.create(10L, 20L, invalidDuration));
			assertEquals(ServiceFailure.VALIDATION_ERROR, ex.failure);
		}

		assertEquals(0, routes.createCount());
		assertEquals(0, routes.size());
	}

	@Test
	void createAndUpdateRejectDuplicateOrderedEndpointsWhileAllowingSelfUpdate() {
		routes.seed(new Route(1L, 10L, 20L, 720, ActiveStatus.ACTIVE));
		Route reverse = routes.seed(new Route(2L, 20L, 10L, 720, ActiveStatus.ACTIVE));

		ServiceException createDup = assertThrows(ServiceException.class, () -> service.create(10L, 20L, 600));
		assertEquals(ServiceFailure.ROUTE_ALREADY_EXISTS, createDup.failure);

		ServiceException updateDup = assertThrows(
			ServiceException.class,
			() -> service.update(2L, 10L, 20L, 600, ActiveStatus.ACTIVE)
		);
		assertEquals(ServiceFailure.ROUTE_ALREADY_EXISTS, updateDup.failure);
		assertEquals(0, routes.createCount());
		assertEquals(0, routes.updateCount());
		assertEquals(reverse, routes.get(2L).orElseThrow());

		Route selfUpdated = service.update(1L, 10L, 20L, 660, ActiveStatus.ACTIVE);
		assertEquals(660, selfUpdated.estimatedDurationMinutes());
		assertEquals(1, routes.updateCount());
	}

	@Test
	void updateRejectsMissingRouteNullStatusInvalidEndpointsAndInvalidDurationWithoutSideEffects() {
		Route seeded = routes.seed(new Route(1L, 10L, 20L, 720, ActiveStatus.ACTIVE));

		assertEquals(ServiceFailure.NOT_FOUND, assertThrows(ServiceException.class, () -> service.update(999L, 10L, 20L, 720, ActiveStatus.ACTIVE)).failure);
		assertEquals(ServiceFailure.VALIDATION_ERROR, assertThrows(ServiceException.class, () -> service.update(1L, 10L, 20L, 720, null)).failure);
		assertEquals(ServiceFailure.VALIDATION_ERROR, assertThrows(ServiceException.class, () -> service.update(1L, 10L, 10L, 720, ActiveStatus.ACTIVE)).failure);
		assertEquals(ServiceFailure.NOT_FOUND, assertThrows(ServiceException.class, () -> service.update(1L, 10L, 999L, 720, ActiveStatus.ACTIVE)).failure);

		for (Integer invalidDuration : new Integer[] { null, 0, 10_081 }) {
			ServiceException ex = assertThrows(
				ServiceException.class,
				() -> service.update(1L, 10L, 20L, invalidDuration, ActiveStatus.ACTIVE)
			);
			assertEquals(ServiceFailure.VALIDATION_ERROR, ex.failure);
		}

		assertEquals(0, routes.updateCount());
		assertEquals(seeded, routes.get(1L).orElseThrow());
	}

	@Test
	void updateRejectsEndpointChangeWhenRouteHasAnyTripsWithoutSideEffects() {
		Route seeded = routes.seed(new Route(1L, 10L, 20L, 720, ActiveStatus.ACTIVE));
		routes.setHasAnyTrips(1L, true);

		ServiceException ex = assertThrows(
			ServiceException.class,
			() -> service.update(1L, 10L, 30L, 900, ActiveStatus.ACTIVE)
		);

		assertEquals(ServiceFailure.ROUTE_ENDPOINTS_LOCKED, ex.failure);
		assertEquals(0, routes.updateCount());
		assertEquals(seeded, routes.get(1L).orElseThrow());

		Route durationOnly = service.update(1L, 10L, 20L, 700, ActiveStatus.ACTIVE);
		assertEquals(700, durationOnly.estimatedDurationMinutes());
		assertEquals(1, routes.updateCount());
	}

	@Test
	void updateRejectsRetiringWhenRouteHasActiveTripsAndAllowsWhenIdle() {
		Route busy = routes.seed(new Route(1L, 10L, 20L, 720, ActiveStatus.ACTIVE));
		routes.setHasActiveTrips(1L, true);
		routes.seed(new Route(2L, 20L, 30L, 900, ActiveStatus.ACTIVE));

		ServiceException ex = assertThrows(
			ServiceException.class,
			() -> service.update(1L, 10L, 20L, 720, ActiveStatus.INACTIVE)
		);
		assertEquals(ServiceFailure.ROUTE_IN_USE, ex.failure);
		assertEquals(0, routes.updateCount());
		assertEquals(busy, routes.get(1L).orElseThrow());

		Route retired = service.update(2L, 20L, 30L, 900, ActiveStatus.INACTIVE);
		assertEquals(ActiveStatus.INACTIVE, retired.status());
		assertEquals(1, routes.updateCount());
	}
}
