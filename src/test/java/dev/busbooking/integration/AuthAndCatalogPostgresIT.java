package dev.busbooking.integration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.Base64;
import java.util.List;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import dev.busbooking.composition.HibernateRuntime;
import dev.busbooking.composition.RedisRuntime;
import dev.busbooking.domain.consts.ActiveStatus;
import dev.busbooking.domain.consts.SeatsType;
import dev.busbooking.domain.consts.ServiceFailure;
import dev.busbooking.domain.consts.VehicleStatus;
import dev.busbooking.domain.entities.Location;
import dev.busbooking.domain.entities.Operator;
import dev.busbooking.domain.entities.Route;
import dev.busbooking.domain.entities.Trip;
import dev.busbooking.domain.entities.User;
import dev.busbooking.domain.entities.Vehicle;
import dev.busbooking.domain.services.IAuthService.LoginResult;
import dev.busbooking.domain.services.IAuthService.Principal;
import dev.busbooking.domain.services.ServiceException;
import dev.busbooking.impl.repos.durable.JPALocationRepository;
import dev.busbooking.impl.repos.durable.JPAOperatorRepository;
import dev.busbooking.impl.repos.durable.JPAPaymentLedgerRepository;
import dev.busbooking.impl.repos.durable.JPARouteRepository;
import dev.busbooking.impl.repos.durable.JPATripPublicViewRepository;
import dev.busbooking.impl.repos.durable.JPATripRepository;
import dev.busbooking.impl.repos.durable.JPAUserRepository;
import dev.busbooking.impl.repos.durable.JPAVehicleRepository;
import dev.busbooking.impl.repos.ephemeral.PendingVerificationRepository;
import dev.busbooking.impl.security.HmacJwtTokens;
import dev.busbooking.impl.security.HmacVerificationCodes;
import dev.busbooking.impl.security.Pbkdf2PasswordHasher;
import dev.busbooking.impl.services.AuthService;
import dev.busbooking.impl.services.LocationService;
import dev.busbooking.impl.services.OperatorService;
import dev.busbooking.impl.services.RouteService;
import dev.busbooking.impl.services.TripService;
import dev.busbooking.impl.services.VehicleService;
import dev.busbooking.impl.toolkit.HibernateToolkit;
import dev.busbooking.integration.IntegrationTestSupport.CleanupTracker;
import dev.busbooking.integration.IntegrationTestSupport.IntegrationSettings;
import dev.busbooking.support.RecordingVerificationMailer;

class AuthAndCatalogPostgresIT {
	private static HibernateRuntime hibernate;
	private static HibernateToolkit db;

	private String tag;
	private CleanupTracker tracker;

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
	}

	@AfterEach
	void tearDown() {
		tracker.cleanupPostgres(db);
	}

	@Test
	void unaccentSearchAndVehicleSeatLabelsArrayPersistOnPostgres() {
		JPALocationRepository locationRepo = new JPALocationRepository(db);
		JPAOperatorRepository operatorRepo = new JPAOperatorRepository(db);
		JPAVehicleRepository vehicleRepo = new JPAVehicleRepository(db);

		LocationService locationService = new LocationService(locationRepo);
		OperatorService operatorService = new OperatorService(operatorRepo);
		VehicleService vehicleService = new VehicleService(vehicleRepo, operatorRepo);

		Location createdLocation = locationService.create(
			"Bến xe Đà Nẵng " + tag,
			"Đà Nẵng",
			"185 Tôn Đức Thắng " + tag
		);
		tracker.trackLocation(createdLocation.id());

		List<Location> foundLocations = locationService.search("da nang " + tag);
		assertEquals(1, foundLocations.size());
		assertEquals(createdLocation.id(), foundLocations.getFirst().id());

		Operator createdOperator = operatorService.create(
			"Nhà xe Phương Trang " + tag,
			"80 Trần Hưng Đạo",
			"0901234567",
			"op_" + tag + "@example.com"
		);
		tracker.trackOperator(createdOperator.id());

		List<Operator> foundOperators = operatorService.search("phuong trang " + tag, ActiveStatus.ACTIVE);
		assertEquals(1, foundOperators.size());
		assertEquals(createdOperator.id(), foundOperators.getFirst().id());

		List<String> expectedLabels = List.of("A1", "A2", "B1", "B2");
		Vehicle createdVehicle = vehicleService.create(
			createdOperator.id(),
			"51B " + tag.substring(3, 11),
			"Giường nằm " + tag,
			4,
			expectedLabels
		);
		tracker.trackVehicle(createdVehicle.id());

		List<Vehicle> foundVehicles = vehicleService.search("giuong nam " + tag, createdOperator.id(), VehicleStatus.ACTIVE);
		assertEquals(1, foundVehicles.size());
		assertEquals(expectedLabels, vehicleRepo.get(createdVehicle.id()).orElseThrow().seatLabels());
	}

	@Test
	void registerAndVerifyEmailLifecyclePersistsAcrossRedisAndPostgres() {
		try (RedisRuntime redis = IntegrationTestSupport.requireRedis()) {
			IntegrationSettings settings = IntegrationTestSupport.defaultSettings();
			settings.verificationMaxAttempts = 3;

			JPAUserRepository userRepo = new JPAUserRepository(db);
			PendingVerificationRepository pendingRepo = new PendingVerificationRepository(redis.client());
			RecordingVerificationMailer mailer = new RecordingVerificationMailer();
			String secret = base64Secret((byte) 0x61);

			AuthService authService = new AuthService(
				settings,
				userRepo,
				pendingRepo,
				new HmacVerificationCodes(secret),
				mailer,
				new Pbkdf2PasswordHasher(1_000),
				new HmacJwtTokens(secret, "busbooking-it", 3600)
			);

			String email = "auth_" + tag + "@example.com";
			tracker.trackRedisKey("janitor:verify:pending:" + email);
			tracker.trackRedisKey("janitor:verify:attempts:" + email);
			tracker.trackRedisKey("janitor:verify:cooldown:" + email);

			try {
				User registered = authService.register("Nguyễn Văn A", email, "Password123!", "+84901234567");
				tracker.trackUser(registered.id());
				assertFalse(userRepo.getByEmail(email).orElseThrow().emailVerified());
				assertTrue(pendingRepo.get(email).isPresent());

				String wrongCode = mailer.last().code().equals("000000") ? "111111" : "000000";
				for (int attempt = 0; attempt < settings.verificationMaxAttempts; attempt++) {
					ServiceException ex = assertThrows(ServiceException.class, () -> authService.verifyEmail(email, wrongCode));
					assertEquals(ServiceFailure.INVALID_VERIFICATION_CODE, ex.failure);
				}

				ServiceException locked = assertThrows(ServiceException.class, () -> authService.verifyEmail(email, mailer.last().code()));
				assertEquals(ServiceFailure.RATE_LIMITED, locked.failure);
				assertTrue(pendingRepo.get(email).isEmpty());
				assertFalse(userRepo.getByEmail(email).orElseThrow().emailVerified());

				authService.resendVerification(email);
				assertEquals(2, mailer.count());
				authService.verifyEmail(email, mailer.last().code());

				assertTrue(userRepo.getByEmail(email).orElseThrow().emailVerified());
				assertTrue(pendingRepo.get(email).isEmpty());

				LoginResult login = authService.login(email, "Password123!");
				Principal principal = authService.authenticate(login.token());
				assertEquals(registered.id(), principal.userId());
			} finally {
				tracker.cleanupRedis(redis.client());
			}
		}
	}

	@Test
	void catalogLifecycleEnforcesPostgresDependencyLocks() {
		JPALocationRepository locationRepo = new JPALocationRepository(db);
		JPAOperatorRepository operatorRepo = new JPAOperatorRepository(db);
		JPARouteRepository routeRepo = new JPARouteRepository(db);
		JPAVehicleRepository vehicleRepo = new JPAVehicleRepository(db);
		JPATripRepository tripRepo = new JPATripRepository(db);
		JPATripPublicViewRepository viewRepo = new JPATripPublicViewRepository(db);
		JPAPaymentLedgerRepository ledgerRepo = new JPAPaymentLedgerRepository(db);

		OperatorService operatorService = new OperatorService(operatorRepo);
		RouteService routeService = new RouteService(routeRepo, locationRepo);
		VehicleService vehicleService = new VehicleService(vehicleRepo, operatorRepo);
		TripService tripService = new TripService(
			IntegrationTestSupport.defaultSettings(),
			tripRepo,
			viewRepo,
			routeRepo,
			vehicleRepo,
			ledgerRepo
		);

		Location origin = IntegrationTestSupport.seedLocation(locationRepo, tracker, "Origin " + tag, "Ha Noi", "Addr 1 " + tag);
		Location destination = IntegrationTestSupport.seedLocation(locationRepo, tracker, "Dest " + tag, "Da Nang", "Addr 2 " + tag);
		Location altDestination = IntegrationTestSupport.seedLocation(locationRepo, tracker, "Alt " + tag, "Hue", "Addr 3 " + tag);
		Operator operator = IntegrationTestSupport.seedOperator(operatorRepo, tracker, tag, "Op " + tag);
		Operator otherOperator = IntegrationTestSupport.seedOperator(operatorRepo, tracker, tag + "2", "Op2 " + tag);
		Route route = IntegrationTestSupport.seedRoute(routeRepo, tracker, origin.id(), destination.id());
		Vehicle vehicle = IntegrationTestSupport.seedVehicle(vehicleRepo, tracker, tag, operator.id(), 40, List.of());

		long dep = System.currentTimeMillis() + 3 * 60 * 60_000L;
		Trip trip = tripService.create(route.id(), vehicle.id(), dep, dep + 2 * 60 * 60_000L, 150_000L, SeatsType.OPEN_SEATING, 40, null, 15);
		tracker.trackTrip(trip.id());

		ServiceException opInUse = assertThrows(
			ServiceException.class,
			() -> operatorService.update(operator.id(), operator.name(), operator.address(), operator.phone(), operator.email(), ActiveStatus.INACTIVE)
		);
		assertEquals(ServiceFailure.OPERATOR_IN_USE, opInUse.failure);

		ServiceException routeEndpointsLocked = assertThrows(
			ServiceException.class,
			() -> routeService.update(route.id(), origin.id(), altDestination.id(), 180, ActiveStatus.ACTIVE)
		);
		assertEquals(ServiceFailure.ROUTE_ENDPOINTS_LOCKED, routeEndpointsLocked.failure);

		ServiceException routeInUse = assertThrows(
			ServiceException.class,
			() -> routeService.update(route.id(), origin.id(), destination.id(), 120, ActiveStatus.INACTIVE)
		);
		assertEquals(ServiceFailure.ROUTE_IN_USE, routeInUse.failure);

		ServiceException vehicleRetireInUse = assertThrows(
			ServiceException.class,
			() -> vehicleService.update(vehicle.id(), operator.id(), vehicle.licensePlate(), vehicle.vehicleType(), vehicle.seatCapacity(), null, VehicleStatus.MAINTENANCE)
		);
		assertEquals(ServiceFailure.VEHICLE_IN_USE, vehicleRetireInUse.failure);

		ServiceException vehicleTransferInUse = assertThrows(
			ServiceException.class,
			() -> vehicleService.update(vehicle.id(), otherOperator.id(), vehicle.licensePlate(), vehicle.vehicleType(), vehicle.seatCapacity(), null, VehicleStatus.ACTIVE)
		);
		assertEquals(ServiceFailure.VEHICLE_IN_USE, vehicleTransferInUse.failure);
	}

	private static String base64Secret(byte fill) {
		byte[] bytes = new byte[32];
		Arrays.fill(bytes, fill);
		return Base64.getEncoder().encodeToString(bytes);
	}
}
