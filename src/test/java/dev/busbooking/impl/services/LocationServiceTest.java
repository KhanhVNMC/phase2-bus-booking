package dev.busbooking.impl.services;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import dev.busbooking.domain.consts.ServiceFailure;
import dev.busbooking.domain.entities.Location;
import dev.busbooking.domain.services.ServiceException;
import dev.busbooking.support.InMemoryLocationRepository;
import dev.busbooking.utils.Snowflake;

class LocationServiceTest {
	private InMemoryLocationRepository locations;
	private LocationService service;

	@BeforeAll
	static void configureSnowflake() {
		Snowflake.configureGlobal(new Snowflake(0));
	}

	@BeforeEach
	void setUp() {
		locations = new InMemoryLocationRepository();
		service = new LocationService(locations);
	}

	@Test
	void getReturnsExistingLocationAndRejectsMissing() {
		Location seeded = locations.seed(new Location(1L, "Ben xe My Dinh", "Ha Noi", "20 Pham Hung"));

		assertEquals(seeded, service.get(1L));

		ServiceException ex = assertThrows(ServiceException.class, () -> service.get(999L));
		assertEquals(ServiceFailure.NOT_FOUND, ex.failure);
	}

	@Test
	void searchTrimsBlankToNullAndDelegatesQuery() {
		Location hanoi = locations.seed(new Location(1L, "Ben xe My Dinh", "Ha Noi", "20 Pham Hung"));
		locations.seed(new Location(2L, "Ben xe Mien Dong", "TP HCM", "292 Dinh Bo Linh"));

		List<Location> all = service.search("   ");
		assertNull(locations.lastSearchText());
		assertEquals(2, all.size());

		List<Location> matched = service.search("  Ha Noi  ");
		assertEquals("Ha Noi", locations.lastSearchText());
		assertEquals(List.of(hanoi), matched);
	}

	@Test
	void createAndUpdateTrimFieldsAndPreserveId() {
		Location created = service.create("  Ben xe My Dinh  ", "  Ha Noi  ", "  20 Pham Hung  ");

		assertTrue(created.id() > 0);
		assertEquals("Ben xe My Dinh", created.name());
		assertEquals("Ha Noi", created.province());
		assertEquals("20 Pham Hung", created.address());
		assertEquals(1, locations.size());

		Location updated = service.update(created.id(), "  Ben xe Giap Bat  ", "  Ha Noi  ", "  Km6 Giai Phong  ");

		assertEquals(created.id(), updated.id());
		assertEquals("Ben xe Giap Bat", updated.name());
		assertEquals("Km6 Giai Phong", updated.address());
		assertEquals(updated, locations.get(created.id()).orElseThrow());
	}

	@Test
	void createAndUpdateRejectInvalidFieldsWithoutSideEffects() {
		Location seeded = locations.seed(new Location(1L, "Ben xe My Dinh", "Ha Noi", "20 Pham Hung"));
		String[][] invalidCases = {
			{ null, "Ha Noi", "20 Pham Hung" },
			{ "   ", "Ha Noi", "20 Pham Hung" },
			{ "a".repeat(101), "Ha Noi", "20 Pham Hung" },
			{ "Ben\nxe", "Ha Noi", "20 Pham Hung" },
			{ "Ben xe", null, "20 Pham Hung" },
			{ "Ben xe", "   ", "20 Pham Hung" },
			{ "Ben xe", "a".repeat(101), "20 Pham Hung" },
			{ "Ben xe", "Ha Noi", null },
			{ "Ben xe", "Ha Noi", "   " },
			{ "Ben xe", "Ha Noi", "a".repeat(256) },
			{ "Ben xe", "Ha Noi", "20\tPham Hung" }
		};

		for (String[] input : invalidCases) {
			ServiceException createEx = assertThrows(
				ServiceException.class,
				() -> service.create(input[0], input[1], input[2])
			);
			assertEquals(ServiceFailure.VALIDATION_ERROR, createEx.failure);

			ServiceException updateEx = assertThrows(
				ServiceException.class,
				() -> service.update(1L, input[0], input[1], input[2])
			);
			assertEquals(ServiceFailure.VALIDATION_ERROR, updateEx.failure);
		}

		assertEquals(0, locations.createCount());
		assertEquals(0, locations.updateCount());
		assertEquals(seeded, locations.get(1L).orElseThrow());
	}

	@Test
	void createAndUpdateRejectDuplicateIdentityWhileAllowingSelfUpdate() {
		locations.seed(new Location(1L, "Ben xe My Dinh", "Ha Noi", "20 Pham Hung"));
		Location second = locations.seed(new Location(2L, "Ben xe Mien Dong", "TP HCM", "292 Dinh Bo Linh"));

		ServiceException createDup = assertThrows(
			ServiceException.class,
			() -> service.create("ben xe my dinh", "HA NOI", "20 pham hung")
		);
		assertEquals(ServiceFailure.LOCATION_ALREADY_EXISTS, createDup.failure);

		ServiceException updateDup = assertThrows(
			ServiceException.class,
			() -> service.update(2L, "BEN XE MY DINH", "ha noi", "20 PHAM HUNG")
		);
		assertEquals(ServiceFailure.LOCATION_ALREADY_EXISTS, updateDup.failure);
		assertEquals(0, locations.createCount());
		assertEquals(0, locations.updateCount());
		assertEquals(second, locations.get(2L).orElseThrow());

		Location selfUpdated = service.update(1L, "Ben xe My Dinh", "Ha Noi", "20 Pham Hung");
		assertEquals(1L, selfUpdated.id());
		assertEquals(1, locations.updateCount());
	}

	@Test
	void updateRejectsMissingLocationWithoutSideEffects() {
		ServiceException ex = assertThrows(
			ServiceException.class,
			() -> service.update(999L, "Ben xe", "Ha Noi", "20 Pham Hung")
		);

		assertEquals(ServiceFailure.NOT_FOUND, ex.failure);
		assertEquals(0, locations.updateCount());
	}
}
