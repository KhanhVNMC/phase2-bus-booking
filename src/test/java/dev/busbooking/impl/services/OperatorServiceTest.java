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
import dev.busbooking.domain.consts.ServiceFailure;
import dev.busbooking.domain.entities.Operator;
import dev.busbooking.domain.services.ServiceException;
import dev.busbooking.support.InMemoryOperatorRepository;
import dev.busbooking.utils.Snowflake;

class OperatorServiceTest {
	private InMemoryOperatorRepository operators;
	private OperatorService service;

	@BeforeAll
	static void configureSnowflake() {
		Snowflake.configureGlobal(new Snowflake(0));
	}

	@BeforeEach
	void setUp() {
		operators = new InMemoryOperatorRepository();
		service = new OperatorService(operators);
	}

	@Test
	void getReturnsExistingOperatorAndRejectsMissing() {
		Operator seeded = operators.seed(operator(1L, "Phuong Trang", "pt@example.com", ActiveStatus.ACTIVE));

		assertEquals(seeded, service.get(1L));

		ServiceException ex = assertThrows(ServiceException.class, () -> service.get(999L));
		assertEquals(ServiceFailure.NOT_FOUND, ex.failure);
	}

	@Test
	void searchTrimsBlankToNullAndFiltersByStatus() {
		Operator active = operators.seed(operator(1L, "Phuong Trang", "pt@example.com", ActiveStatus.ACTIVE));
		operators.seed(operator(2L, "Thanh Buoi", "tb@example.com", ActiveStatus.INACTIVE));

		assertEquals(2, service.search("   ", null).size());
		assertNull(operators.lastSearchText());

		List<Operator> found = service.search("  Phuong  ", ActiveStatus.ACTIVE);
		assertEquals("Phuong", operators.lastSearchText());
		assertEquals(ActiveStatus.ACTIVE, operators.lastSearchStatus());
		assertEquals(List.of(active), found);
	}

	@Test
	void createDefaultsToActiveAndNormalizesFields() {
		Operator created = service.create(
			"  Phuong Trang  ",
			"  80 Tran Hung Dao  ",
			"+84 901.234-567",
			"  Contact@Futa.VN  "
		);

		assertTrue(created.id() > 0);
		assertEquals("Phuong Trang", created.name());
		assertEquals("80 Tran Hung Dao", created.address());
		assertEquals("0901234567", created.phone());
		assertEquals("contact@futa.vn", created.email());
		assertEquals(ActiveStatus.ACTIVE, created.status());
		assertTrue(created.createdAt() > 0);
		assertEquals(1, operators.size());
	}

	@Test
	void updatePreservesCreatedAtAndAllowsRetiringWithoutInServiceVehicles() {
		Operator seeded = operators.seed(operator(1L, "Phuong Trang", "pt@example.com", ActiveStatus.ACTIVE));

		Operator updated = service.update(
			1L,
			"  Phuong Trang Express  ",
			"  81 Tran Hung Dao  ",
			"+84912345678",
			"  NEW@FUTA.VN  ",
			ActiveStatus.INACTIVE
		);

		assertEquals(1L, updated.id());
		assertEquals("Phuong Trang Express", updated.name());
		assertEquals("81 Tran Hung Dao", updated.address());
		assertEquals("0912345678", updated.phone());
		assertEquals("new@futa.vn", updated.email());
		assertEquals(ActiveStatus.INACTIVE, updated.status());
		assertEquals(seeded.createdAt(), updated.createdAt());
		assertEquals(updated, operators.get(1L).orElseThrow());
	}

	@Test
	void createAndUpdateRejectInvalidInputsAndNullStatusWithoutSideEffects() {
		Operator seeded = operators.seed(operator(1L, "Phuong Trang", "pt@example.com", ActiveStatus.ACTIVE));
		String[][] invalidCases = {
			{ "   ", "Address", "0901234567", "a@example.com" },
			{ "a".repeat(151), "Address", "0901234567", "a@example.com" },
			{ "Bad\nName", "Address", "0901234567", "a@example.com" },
			{ "Valid", "   ", "0901234567", "a@example.com" },
			{ "Valid", "a".repeat(256), "0901234567", "a@example.com" },
			{ "Valid", "Address", "+14155552671", "a@example.com" },
			{ "Valid", "Address", "0901234567", "not-an-email" }
		};

		for (String[] input : invalidCases) {
			ServiceException createEx = assertThrows(
				ServiceException.class,
				() -> service.create(input[0], input[1], input[2], input[3])
			);
			assertEquals(ServiceFailure.VALIDATION_ERROR, createEx.failure);

			ServiceException updateEx = assertThrows(
				ServiceException.class,
				() -> service.update(1L, input[0], input[1], input[2], input[3], ActiveStatus.ACTIVE)
			);
			assertEquals(ServiceFailure.VALIDATION_ERROR, updateEx.failure);
		}

		ServiceException nullStatus = assertThrows(
			ServiceException.class,
			() -> service.update(1L, "Phuong Trang", "Address", "0901234567", "pt@example.com", null)
		);
		assertEquals(ServiceFailure.VALIDATION_ERROR, nullStatus.failure);
		assertEquals(0, operators.createCount());
		assertEquals(0, operators.updateCount());
		assertEquals(seeded, operators.get(1L).orElseThrow());
	}

	@Test
	void createAndUpdateRejectDuplicateNameOrEmailWhileAllowingSelfUpdate() {
		operators.seed(operator(1L, "Phuong Trang", "pt@example.com", ActiveStatus.ACTIVE));
		Operator second = operators.seed(operator(2L, "Thanh Buoi", "tb@example.com", ActiveStatus.ACTIVE));

		ServiceException dupNameCreate = assertThrows(
			ServiceException.class,
			() -> service.create("phuong trang", "Address", "0901234567", "other@example.com")
		);
		assertEquals(ServiceFailure.OPERATOR_ALREADY_EXISTS, dupNameCreate.failure);

		ServiceException dupEmailCreate = assertThrows(
			ServiceException.class,
			() -> service.create("Other Bus", "Address", "0901234567", "PT@EXAMPLE.COM")
		);
		assertEquals(ServiceFailure.OPERATOR_ALREADY_EXISTS, dupEmailCreate.failure);

		ServiceException dupNameUpdate = assertThrows(
			ServiceException.class,
			() -> service.update(2L, "PHUONG TRANG", "Address", "0901234567", "tb@example.com", ActiveStatus.ACTIVE)
		);
		assertEquals(ServiceFailure.OPERATOR_ALREADY_EXISTS, dupNameUpdate.failure);

		ServiceException dupEmailUpdate = assertThrows(
			ServiceException.class,
			() -> service.update(2L, "Thanh Buoi", "Address", "0901234567", "pt@example.com", ActiveStatus.ACTIVE)
		);
		assertEquals(ServiceFailure.OPERATOR_ALREADY_EXISTS, dupEmailUpdate.failure);
		assertEquals(0, operators.createCount());
		assertEquals(0, operators.updateCount());
		assertEquals(second, operators.get(2L).orElseThrow());

		Operator selfUpdated = service.update(1L, "Phuong Trang", "New Addr", "0901234567", "pt@example.com", ActiveStatus.ACTIVE);
		assertEquals("New Addr", selfUpdated.address());
		assertEquals(1, operators.updateCount());
	}

	@Test
	void updateRejectsMissingOperatorWithoutSideEffects() {
		ServiceException ex = assertThrows(
			ServiceException.class,
			() -> service.update(999L, "Name", "Addr", "0901234567", "a@example.com", ActiveStatus.ACTIVE)
		);

		assertEquals(ServiceFailure.NOT_FOUND, ex.failure);
		assertEquals(0, operators.updateCount());
	}

	@Test
	void updateRejectsRetiringWhenOperatorOwnsInServiceVehiclesWithoutSideEffects() {
		Operator seeded = operators.seed(operator(1L, "Phuong Trang", "pt@example.com", ActiveStatus.ACTIVE));
		operators.setOwnsInServiceVehicles(1L, true);

		ServiceException ex = assertThrows(
			ServiceException.class,
			() -> service.update(1L, "Phuong Trang", "Addr", "0901234567", "pt@example.com", ActiveStatus.INACTIVE)
		);

		assertEquals(ServiceFailure.OPERATOR_IN_USE, ex.failure);
		assertEquals(0, operators.updateCount());
		assertEquals(seeded, operators.get(1L).orElseThrow());

		Operator keptActive = service.update(1L, "Phuong Trang", "Updated Addr", "0901234567", "pt@example.com", ActiveStatus.ACTIVE);
		assertEquals(ActiveStatus.ACTIVE, keptActive.status());
		assertEquals(1, operators.updateCount());
	}

	private static Operator operator(long id, String name, String email, ActiveStatus status) {
		return new Operator(id, name, "80 Tran Hung Dao", "0901234567", email, status, 1_000L);
	}
}
