package dev.busbooking.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import dev.busbooking.api.controllers.AdminResourceController;
import dev.busbooking.api.controllers.AuthController;
import dev.busbooking.api.controllers.BookingController;
import dev.busbooking.api.controllers.PaymentController;
import dev.busbooking.api.controllers.TripController;
import dev.busbooking.api.dto.ResponseMapper;
import dev.busbooking.domain.consts.ActiveStatus;
import dev.busbooking.domain.consts.BookingStatus;
import dev.busbooking.domain.consts.PaymentOutcome;
import dev.busbooking.domain.consts.SeatsType;
import dev.busbooking.domain.consts.ServiceFailure;
import dev.busbooking.domain.consts.TripStatus;
import dev.busbooking.domain.consts.UserRole;
import dev.busbooking.domain.consts.VehicleStatus;
import dev.busbooking.domain.entities.Booking;
import dev.busbooking.domain.entities.Location;
import dev.busbooking.domain.entities.Operator;
import dev.busbooking.domain.entities.PaymentLedgerEntry;
import dev.busbooking.domain.entities.Route;
import dev.busbooking.domain.entities.SeatSet;
import dev.busbooking.domain.entities.Trip;
import dev.busbooking.domain.entities.TripPublicView;
import dev.busbooking.domain.entities.User;
import dev.busbooking.domain.entities.Vehicle;
import dev.busbooking.domain.repos.durable.ITripPublicViewRepository;
import dev.busbooking.domain.services.IBookingService;
import dev.busbooking.domain.services.ILocationService;
import dev.busbooking.domain.services.ServiceException;
import dev.busbooking.impl.security.HmacJwtTokens;
import dev.busbooking.impl.security.HmacWebhookSignatures;
import dev.busbooking.impl.services.AuthService;
import dev.busbooking.impl.services.BookingService;
import dev.busbooking.impl.services.LocationService;
import dev.busbooking.impl.services.OperatorService;
import dev.busbooking.impl.services.RouteService;
import dev.busbooking.impl.services.TripService;
import dev.busbooking.impl.services.UserService;
import dev.busbooking.impl.services.VehicleService;
import dev.busbooking.support.FastPasswordHasher;
import dev.busbooking.support.ImmediateTransactionExecutor;
import dev.busbooking.support.InMemoryBookingRepository;
import dev.busbooking.support.InMemoryLocationRepository;
import dev.busbooking.support.InMemoryOperatorRepository;
import dev.busbooking.support.InMemoryPaymentLedgerRepository;
import dev.busbooking.support.InMemoryPendingVerificationRepository;
import dev.busbooking.support.InMemoryRouteRepository;
import dev.busbooking.support.InMemoryTripRepository;
import dev.busbooking.support.InMemoryUserRepository;
import dev.busbooking.support.InMemoryVehicleRepository;
import dev.busbooking.support.RecordingVerificationMailer;
import dev.busbooking.support.StubPaymentServiceProvider;
import dev.busbooking.support.StubVerificationCodes;
import dev.busbooking.support.TestSettings;
import dev.busbooking.utils.QWordPtr;
import dev.busbooking.utils.Snowflake;
import dev.busbooking.utils.Sputnik;
import io.javalin.Javalin;

class BusBookingApiHttpTest {
	private static final byte[] JWT_SECRET_BYTES = filledBytes(32, (byte) 0x31);
	private static final byte[] OTHER_JWT_SECRET_BYTES = filledBytes(32, (byte) 0x42);
	private static final byte[] WEBHOOK_SECRET_BYTES = filledBytes(32, (byte) 0x53);
	private static final String JWT_SECRET = Base64.getEncoder().encodeToString(JWT_SECRET_BYTES);
	private static final String OTHER_JWT_SECRET = Base64.getEncoder().encodeToString(OTHER_JWT_SECRET_BYTES);
	private static final String WEBHOOK_SECRET = Base64.getEncoder().encodeToString(WEBHOOK_SECRET_BYTES);
	private static final HttpClient HTTP = HttpClient.newHttpClient();
	private static final ObjectMapper JSON = Sputnik.getObjectMapper();

	private TestServer server;

	@BeforeAll
	static void configureSnowflake() {
		Snowflake.configureGlobal(new Snowflake(0));
	}

	@BeforeEach
	void setUp() {
		server = TestServer.start(true, true);
	}

	@AfterEach
	void tearDown() {
		if (server != null) {
			server.close();
		}
	}

	@Test
	void openApiIsPublicAndUsesTheCurrentServer() throws Exception {
		var response = server.send("GET", "/v3/api-docs", null, null, null, null);
		assertEquals(200, response.statusCode());
		assertTrue(response.headers().firstValue("Content-Type").orElse("").contains("application/json"));
		var spec = JSON.readTree(response.body());
		assertEquals("/", spec.at("/servers/0/url").asText());
		assertTrue(spec.at("/paths/~1api~1v2~1bookings/post/responses/201").isObject());
		assertTrue(spec.at("/paths/~1api~1payments~1callback/post/responses/204").isObject());
		assertEquals("X-Gateway-Signature",
			spec.at("/paths/~1api~1payments~1callback/post/parameters/0/name").asText());
		assertEquals(response.body(), server.send("GET", "/openapi.json", null, null, null, null).body());
	}

	@Test
	void swaggerUiLoadsBundledAssetsWithoutAuthentication() throws Exception {
		var page = server.send("GET", "/swagger-ui/index.html", null, null, null, null);
		assertEquals(200, page.statusCode());
		assertTrue(page.body().contains("/v3/api-docs"));
		var css = server.send("GET", "/swagger-ui/swagger-ui.css", null, null, null, null);
		assertEquals(200, css.statusCode());
		assertTrue(css.headers().firstValue("Content-Type").orElse("").contains("text/css"));
		var script = server.send("GET", "/swagger-ui/swagger-ui-bundle.js", null, null, null, null);
		assertEquals(200, script.statusCode());
		assertTrue(script.body().contains("SwaggerUIBundle"));
		var redirect = server.send("GET", "/swagger", null, null, null, null);
		assertEquals("/swagger-ui/index.html", redirect.headers().firstValue("Location").orElseThrow());
	}

	@Test
	void healthReturnsUpAndUnknownPathReturnsJsonNotFound() throws Exception {
		HttpResponse<String> health = server.send("GET", "/api/health", null, null, null, null);
		assertEquals(200, health.statusCode());
		assertEquals("UP", JSON.readTree(health.body()).get("status").asText());

		HttpResponse<String> missing = server.send("GET", "/api/unknown-endpoint", null, null, null, null);
		assertEquals(404, missing.statusCode());
		assertTrue(missing.headers().firstValue("Content-Type").orElse("").contains("json"));
		JsonNode errorBody = JSON.readTree(missing.body());
		assertEquals(404, errorBody.get("status").asInt());
		assertEquals("NOT_FOUND", errorBody.get("error").asText());
		assertEquals("/api/unknown-endpoint", errorBody.get("path").asText());
	}

	@Test
	void publicRoutesIgnoreMissingOrGarbageAuthorizationHeader() throws Exception {
		assertEquals(200, server.send("GET", "/api/locations", null, null, null, null).statusCode());
		assertEquals(200, server.send("GET", "/api/locations", null, "Bearer garbage-token", null, null).statusCode());
		assertEquals(200, server.send("GET", "/api/trips", null, "Basic dXNlcjpwYXNz", null, null).statusCode());
	}

	@Test
	void protectedRoutesRejectInvalidTokensAndAcceptCaseInsensitiveBearer() throws Exception {
		String validToken = server.jwtTokens.issue(1L, UserRole.USER);
		String wrongSecretToken = new HmacJwtTokens(OTHER_JWT_SECRET, "busbooking", 3600).issue(1L, UserRole.USER);
		String expiredToken = new HmacJwtTokens(JWT_SECRET, "busbooking", 0).issue(1L, UserRole.USER);
		String[] parts = validToken.split("\\.");
		String badSigToken = parts[0] + "." + parts[1] + "." + (parts[2].charAt(0) == 'A' ? 'B' : 'A') + parts[2].substring(1);

		for (String authHeader : new String[] { null, "   ", "Bearer " + badSigToken, "Bearer " + wrongSecretToken, "Bearer " + expiredToken }) {
			HttpResponse<String> res = server.send("GET", "/api/auth/me", null, authHeader, null, null);
			assertEquals(401, res.statusCode());
			assertEquals("UNAUTHORIZED", JSON.readTree(res.body()).get("error").asText());
		}

		HttpResponse<String> ok = server.send("GET", "/api/auth/me", null, "bearer " + validToken, null, null);
		assertEquals(200, ok.statusCode());
		assertEquals("user@example.com", JSON.readTree(ok.body()).get("email").asText());
	}

	@Test
	void rbacEnforcesRoleMatrixAcrossUserAdminAndSuperAdminRoutes() throws Exception {
		String userToken = "Bearer " + server.jwtTokens.issue(1L, UserRole.USER);
		String adminToken = "Bearer " + server.jwtTokens.issue(2L, UserRole.ADMIN);
		String superToken = "Bearer " + server.jwtTokens.issue(3L, UserRole.SUPER_ADMIN);

		HttpResponse<String> userToAdmin = server.send("GET", "/api/admin/locations", null, userToken, null, null);
		assertEquals(403, userToAdmin.statusCode());
		assertEquals("FORBIDDEN", JSON.readTree(userToAdmin.body()).get("error").asText());

		HttpResponse<String> adminToUser = server.send("GET", "/api/users/me/bookings", null, adminToken, null, null);
		assertEquals(403, adminToUser.statusCode());
		assertEquals("FORBIDDEN", JSON.readTree(adminToUser.body()).get("error").asText());

		HttpResponse<String> adminToSuper = server.send("PUT", "/api/admin/users/1/role", null, adminToken, null, "{\"role\":\"ADMIN\"}");
		assertEquals(403, adminToSuper.statusCode());
		assertEquals("FORBIDDEN", JSON.readTree(adminToSuper.body()).get("error").asText());

		assertEquals(200, server.send("GET", "/api/users/me/bookings", null, userToken, null, null).statusCode());
		assertEquals(200, server.send("GET", "/api/admin/locations", null, adminToken, null, null).statusCode());

		HttpResponse<String> superChange = server.send("PUT", "/api/admin/users/1/role", null, superToken, null, "{\"role\":\"ADMIN\"}");
		assertEquals(200, superChange.statusCode());
		assertEquals("ADMIN", JSON.readTree(superChange.body()).get("role").asText());
	}

	@ParameterizedTest
	@CsvSource({
		"VALIDATION_ERROR, 400",
		"NOT_FOUND, 404",
		"CONFLICT, 409",
		"INSUFFICIENT_SEATS, 409",
		"RATE_LIMITED, 429",
		"UNAVAILABLE, 503"
	})
	void serviceExceptionsMapToExpectedHttpStatuses(ServiceFailure failure, int expectedStatus) throws Exception {
		server.locationService.injectedFailure = ServiceException.failed(failure, "test failure");

		HttpResponse<String> res = server.send("GET", "/api/locations", null, null, null, null);

		assertEquals(expectedStatus, res.statusCode());
		JsonNode body = JSON.readTree(res.body());
		assertEquals(expectedStatus, body.get("status").asInt());
		assertEquals(failure.name(), body.get("error").asText());
		assertEquals("test failure", body.get("message").asText());
		assertEquals("/api/locations", body.get("path").asText());
	}

	@Test
	void unexpectedExceptionReturns500WithoutLeakingDetails() throws Exception {
		server.locationService.injectedFailure = new RuntimeException("secret-db-password-stack-detail");

		HttpResponse<String> res = server.send("GET", "/api/locations", null, null, null, null);

		assertEquals(500, res.statusCode());
		JsonNode body = JSON.readTree(res.body());
		assertEquals("INTERNAL_ERROR", body.get("error").asText());
		assertEquals("Internal Server Error", body.get("message").asText());
		assertFalse(res.body().contains("secret-db-password-stack-detail"));
	}

	@Test
	void malformedJsonAndUnknownFieldsReturn400InvalidRequest() throws Exception {
		String[] badPayloads = {
			"{broken-json",
			"null",
			"{\"fullName\":\"Alice\",\"email\":\"new@example.com\",\"password\":\"Password123\",\"phone\":\"0901234567\",\"role\":\"SUPER_ADMIN\"}"
		};

		for (String payload : badPayloads) {
			HttpResponse<String> res = server.send("POST", "/api/auth/register", null, null, null, payload);
			assertEquals(400, res.statusCode());
			assertEquals("INVALID_REQUEST", JSON.readTree(res.body()).get("error").asText());
		}
	}

	@Test
	void authControllerReturnsExpectedStatusesAndNoStoreHeaders() throws Exception {
		String registerBody = "{\"fullName\":\"New User\",\"email\":\"newuser@example.com\",\"password\":\"Password123\",\"phone\":\"0901234567\"}";
		HttpResponse<String> register = server.send("POST", "/api/auth/register", null, null, null, registerBody);
		assertEquals(201, register.statusCode());
		assertEquals("no-store", register.headers().firstValue("Cache-Control").orElse(""));
		assertEquals("newuser@example.com", JSON.readTree(register.body()).get("email").asText());

		HttpResponse<String> resend = server.send("POST", "/api/auth/resend-verification", null, null, null, "{\"email\":\"newuser@example.com\"}");
		assertEquals(202, resend.statusCode());
		assertTrue(JSON.readTree(resend.body()).has("message"));

		String otp = server.mailer.last().code();
		HttpResponse<String> verify = server.send("POST", "/api/auth/verify-email", null, null, null, "{\"email\":\"newuser@example.com\",\"code\":\"" + otp + "\"}");
		assertEquals(204, verify.statusCode());
		assertEquals("", verify.body());

		HttpResponse<String> login = server.send("POST", "/api/auth/login", null, null, null, "{\"email\":\"newuser@example.com\",\"password\":\"Password123\"}");
		assertEquals(200, login.statusCode());
		assertEquals("no-store", login.headers().firstValue("Cache-Control").orElse(""));
		JsonNode loginJson = JSON.readTree(login.body());
		assertEquals("Bearer", loginJson.get("tokenType").asText());
		assertFalse(loginJson.get("token").asText().isBlank());
		assertTrue(loginJson.get("user").get("emailVerified").asBoolean());
	}

	@Test
	void paymentCallbackVerifiesSignatureBeforeParsingValidatesBodyAndSettlesPayment() throws Exception {
		long now = System.currentTimeMillis();
		server.bookings.seed(new Booking(500L, "BK-500", 1L, 100L, "Alice", "0901234567", 150_000L, SeatSet.EMPTY, 1, 150_000L, BookingStatus.PAYMENT_HOLDING, now, 0L, 0L));
		server.ledger.seed(PaymentLedgerEntry.payIn(700L, 500L, 150_000L, "TXN-CB-1", now));

		HttpResponse<String> missingSig = server.send("POST", "/api/payments/callback", null, null, null, "{not-valid-json");
		assertEquals(401, missingSig.statusCode());
		assertEquals("UNAUTHORIZED", JSON.readTree(missingSig.body()).get("error").asText());

		HttpResponse<String> wrongSig = server.send("POST", "/api/payments/callback", null, null, "d3Jvbmc=", "{not-valid-json");
		assertEquals(401, wrongSig.statusCode());
		assertEquals("UNAUTHORIZED", JSON.readTree(wrongSig.body()).get("error").asText());

		for (String invalidBody : new String[] { "{\"txnId\":\"   \",\"outcome\":\"APPROVED\"}", "{\"txnId\":\"TXN-CB-1\"}" }) {
			HttpResponse<String> bad = server.send("POST", "/api/payments/callback", null, null, signWebhook(invalidBody), invalidBody);
			assertEquals(400, bad.statusCode());
			assertEquals("VALIDATION_ERROR", JSON.readTree(bad.body()).get("error").asText());
		}
		assertEquals(0, server.bookingService.settlePaymentCalls);

		String validBody = "{\"txnId\":\"  TXN-CB-1  \",\"outcome\":\"APPROVED\"}";
		HttpResponse<String> ok = server.send("POST", "/api/payments/callback", null, null, signWebhook(validBody), validBody);
		assertEquals(204, ok.statusCode());
		assertEquals(1, server.bookingService.settlePaymentCalls);
		assertEquals("TXN-CB-1", server.bookingService.lastSettleTxnId);
		assertEquals(PaymentOutcome.APPROVED, server.bookingService.lastSettleOutcome);
		assertEquals(BookingStatus.CONFIRMED, server.bookings.get(500L).orElseThrow().status());
	}

	@Test
	void bookingControllerHandlesV2HoldInstantPayAndV1Legacy() throws Exception {
		String userToken = "Bearer " + server.jwtTokens.issue(1L, UserRole.USER);
		String adminToken = "Bearer " + server.jwtTokens.issue(2L, UserRole.ADMIN);
		String body = "{\"tripId\":\"100\",\"passengerName\":\"Alice\",\"passengerPhone\":\"0901234567\",\"quantity\":1}";

		HttpResponse<String> v2Hold = server.send("POST", "/api/v2/bookings", null, userToken, null, body);
		assertEquals(201, v2Hold.statusCode());
		JsonNode holdJson = JSON.readTree(v2Hold.body());
		assertEquals("PAYMENT_HOLDING", holdJson.get("status").asText());
		assertEquals("/pay/gateway/TXN-1", holdJson.get("paymentUrl").asText());
		assertEquals(1, server.bookingService.holdCalls);

		HttpResponse<String> instant = server.send("POST", "/api/v2/bookings", "instantly", userToken, null, body);
		assertEquals(201, instant.statusCode());
		JsonNode instantJson = JSON.readTree(instant.body());
		assertEquals("CONFIRMED", instantJson.get("status").asText());
		assertTrue(instantJson.get("paymentUrl").isNull());
		assertEquals(1, server.bookingService.holdWithoutPaymentCalls);
		assertEquals(1, server.bookingService.settleWithoutPaymentCalls);
		assertEquals(PaymentOutcome.APPROVED, server.bookingService.lastInstantOutcome);

		assertEquals(403, server.send("POST", "/api/bookings", null, adminToken, null, body).statusCode());

		HttpResponse<String> legacy = server.send("POST", "/api/bookings", null, userToken, null, body);
		assertEquals(201, legacy.statusCode());
		JsonNode legacyJson = JSON.readTree(legacy.body());
		assertEquals("CONFIRMED", legacyJson.get("status").asText());
		assertTrue(legacyJson.get("paymentUrl").isNull());
		assertEquals(1, server.bookingService.bookLegacyCalls);
	}

	@Test
	void bookingControllerReturns410GoneWithoutAuthWhenApiV1Disabled() throws Exception {
		try (TestServer disabledV1 = TestServer.start(false, true)) {
			HttpResponse<String> res = disabledV1.send("POST", "/api/bookings", null, null, null, "{}");
			assertEquals(410, res.statusCode());
			assertEquals("GONE", JSON.readTree(res.body()).get("error").asText());
		}
	}

	@Test
	void tripAndAdminResourceControllersValidateParametersAndHandleValidFlows() throws Exception {
		String adminToken = "Bearer " + server.jwtTokens.issue(2L, UserRole.ADMIN);

		String[][] badParamRequests = {
			{ "GET", "/api/trips/abc", null, null },
			{ "GET", "/api/trips/0", null, null },
			{ "GET", "/api/trips", "departureDate=31-12-2026", null },
			{ "GET", "/api/admin/trips", "status=UNKNOWN", adminToken },
			{ "GET", "/api/admin/vehicles", "status=BROKEN", adminToken },
			{ "GET", "/api/admin/bookings", "tripId=-5", adminToken }
		};
		for (String[] req : badParamRequests) {
			HttpResponse<String> res = server.send(req[0], req[1], req[2], req[3], null, null);
			assertEquals(400, res.statusCode());
			assertEquals("VALIDATION_ERROR", JSON.readTree(res.body()).get("error").asText());
		}

		HttpResponse<String> createdLoc = server.send(
			"POST", "/api/admin/locations", null, adminToken, null,
			"{\"name\":\"Ben xe Hue\",\"province\":\"Thua Thien Hue\",\"address\":\"97 An Duong Vuong\"}"
		);
		assertEquals(201, createdLoc.statusCode());
		assertEquals("Ben xe Hue", JSON.readTree(createdLoc.body()).get("name").asText());

		LocalDate futureDate = LocalDate.now(Sputnik.VIETNAM).plusDays(10);
		String tripBody = String.format(
			"{\"routeId\":\"50\",\"vehicleId\":\"60\",\"departureTime\":\"%sT08:30:00\",\"arrivalTime\":\"%sT12:30:00\",\"price\":180000,\"seatsType\":\"OPEN_SEATING\",\"totalSeats\":30}",
			futureDate, futureDate
		);
		HttpResponse<String> createdTrip = server.send("POST", "/api/admin/trips", null, adminToken, null, tripBody);
		assertEquals(201, createdTrip.statusCode());
		JsonNode tripJson = JSON.readTree(createdTrip.body());
		assertEquals(30, tripJson.get("availableSeats").asInt());
		assertEquals("Ha Noi", tripJson.get("route").get("origin").asText());
		assertEquals("Futa", tripJson.get("vehicle").get("operatorName").asText());

		HttpResponse<String> searchedTrips = server.send("GET", "/api/trips", "originId=10&destinationId=11&departureDate=" + futureDate, null, null, null);
		assertEquals(200, searchedTrips.statusCode());
		JsonNode list = JSON.readTree(searchedTrips.body());
		assertEquals(1, list.size());
		assertEquals(tripJson.get("id").asText(), list.get(0).get("id").asText());
	}

	private static byte[] filledBytes(int length, byte value) {
		byte[] bytes = new byte[length];
		Arrays.fill(bytes, value);
		return bytes;
	}

	private static String signWebhook(String body) throws Exception {
		Mac mac = Mac.getInstance("HmacSHA256");
		mac.init(new SecretKeySpec(WEBHOOK_SECRET_BYTES, "HmacSHA256"));
		return Base64.getEncoder().encodeToString(mac.doFinal(body.getBytes(StandardCharsets.UTF_8)));
	}

	private static final class TestServer implements AutoCloseable {
		final TestSettings settings = new TestSettings();
		final InMemoryUserRepository users = new InMemoryUserRepository();
		final InMemoryPendingVerificationRepository pending = new InMemoryPendingVerificationRepository();
		final StubVerificationCodes codes = new StubVerificationCodes();
		final RecordingVerificationMailer mailer = new RecordingVerificationMailer();
		final FastPasswordHasher hasher = new FastPasswordHasher();
		final HmacJwtTokens jwtTokens = new HmacJwtTokens(JWT_SECRET, "busbooking", 3600);
		final InMemoryLocationRepository locations = new InMemoryLocationRepository();
		final InMemoryOperatorRepository operators = new InMemoryOperatorRepository();
		final InMemoryRouteRepository routes = new InMemoryRouteRepository();
		final InMemoryVehicleRepository vehicles = new InMemoryVehicleRepository();
		final InMemoryTripRepository trips = new InMemoryTripRepository();
		final InMemoryBookingRepository bookings = new InMemoryBookingRepository();
		final InMemoryPaymentLedgerRepository ledger = new InMemoryPaymentLedgerRepository();
		final StubPaymentServiceProvider psp = new StubPaymentServiceProvider();
		final InterceptingLocationService locationService;
		final SpyBookingService bookingService;
		final Javalin app;

		private TestServer(boolean apiV1Enabled, boolean instantPayEnabled) {
			settings.apiV1Enabled = apiV1Enabled;
			settings.instantPayPathEnabled = instantPayEnabled;

			users.seed(new User(1L, "Normal User", "user@example.com", "fast$Password123", "0901234567", UserRole.USER, ActiveStatus.ACTIVE, true, 1_000L, 1_000L));
			users.seed(new User(2L, "Admin User", "admin@example.com", "fast$Password123", "0901234568", UserRole.ADMIN, ActiveStatus.ACTIVE, true, 1_000L, 1_000L));
			users.seed(new User(3L, "Super Admin", "super@example.com", "fast$Password123", "0901234569", UserRole.SUPER_ADMIN, ActiveStatus.ACTIVE, true, 1_000L, 1_000L));

			locations.seed(new Location(10L, "Ha Noi", "Ha Noi", "20 Pham Hung"));
			locations.seed(new Location(11L, "Da Nang", "Da Nang", "185 Ton Duc Thang"));
			operators.seed(new Operator(30L, "Futa", "80 THD", "0901234567", "futa@example.com", ActiveStatus.ACTIVE, 1_000L));
			routes.seed(new Route(50L, 10L, 11L, 720, ActiveStatus.ACTIVE));
			vehicles.seed(new Vehicle(60L, 30L, "51B 123.45", "Coach", 40, List.of(), VehicleStatus.ACTIVE, 1_000L));
			long futureDep = System.currentTimeMillis() + 3 * 60 * 60_000L;
			trips.seed(new Trip(100L, 50L, 60L, futureDep, futureDep + 2 * 60 * 60_000L, 150_000L, SeatsType.OPEN_SEATING, TripStatus.SCHEDULED, 1_000L, 15, 40, List.of(), 0, SeatSet.EMPTY));

			AuthService authService = new AuthService(settings, users, pending, codes, mailer, hasher, jwtTokens);
			UserService userService = new UserService(users);
			locationService = new InterceptingLocationService(new LocationService(locations));
			OperatorService operatorService = new OperatorService(operators);
			RouteService routeService = new RouteService(routes, locations);
			VehicleService vehicleService = new VehicleService(vehicles, operators);
			ITripPublicViewRepository viewRepo = new DynamicTripPublicViewRepository(trips, routes, locations, vehicles, operators);
			TripService tripService = new TripService(settings, trips, viewRepo, routes, vehicles, ledger);
			bookingService = new SpyBookingService(new BookingService(settings, new ImmediateTransactionExecutor(), bookings, trips, users, ledger, psp));

			ResponseMapper mapper = new ResponseMapper(locationService, operatorService, tripService);
			BusBookingAPI api = new BusBookingAPI(
				new AuthenticationMiddleware(authService),
				new AuthController(authService, userService),
				new TripController(tripService),
				new BookingController(settings, bookingService, mapper),
				new AdminResourceController(locationService, operatorService, routeService, vehicleService, mapper),
				new PaymentController(bookingService, new HmacWebhookSignatures(WEBHOOK_SECRET))
			);
			app = api.start("127.0.0.1", 0);
		}

		static TestServer start(boolean apiV1Enabled, boolean instantPayEnabled) {
			return new TestServer(apiV1Enabled, instantPayEnabled);
		}

		HttpResponse<String> send(String method, String path, String query, String authorization, String gatewaySignature, String body) throws Exception {
			URI uri = new URI("http", null, "127.0.0.1", app.port(), path, query, null);
			HttpRequest.Builder builder = HttpRequest.newBuilder(uri);
			if (authorization != null) {
				builder.header("Authorization", authorization);
			}
			if (gatewaySignature != null) {
				builder.header(PaymentController.SIGNATURE_HEADER, gatewaySignature);
			}
			if (body != null) {
				builder.header("Content-Type", "application/json");
				builder.method(method, HttpRequest.BodyPublishers.ofString(body));
			} else {
				builder.method(method, HttpRequest.BodyPublishers.noBody());
			}
			return HTTP.send(builder.build(), HttpResponse.BodyHandlers.ofString());
		}

		@Override
		public void close() {
			app.stop();
		}
	}

	private static final class InterceptingLocationService implements ILocationService {
		private final ILocationService delegate;
		RuntimeException injectedFailure;

		InterceptingLocationService(ILocationService delegate) {
			this.delegate = delegate;
		}

		@Override
		public Location get(long locationId) {
			return delegate.get(locationId);
		}

		@Override
		public List<Location> search(String searchText) {
			if (injectedFailure != null) {
				throw injectedFailure;
			}
			return delegate.search(searchText);
		}

		@Override
		public Location create(String name, String province, String address) {
			return delegate.create(name, province, address);
		}

		@Override
		public Location update(long locationId, String name, String province, String address) {
			return delegate.update(locationId, name, province, address);
		}
	}

	private static final class SpyBookingService implements IBookingService {
		private final IBookingService delegate;
		int holdCalls;
		int holdWithoutPaymentCalls;
		int settleWithoutPaymentCalls;
		int bookLegacyCalls;
		int settlePaymentCalls;
		PaymentOutcome lastInstantOutcome;
		String lastSettleTxnId;
		PaymentOutcome lastSettleOutcome;

		SpyBookingService(IBookingService delegate) {
			this.delegate = delegate;
		}

		@Override
		public PaymentHold hold(long userId, long tripId, String passengerName, String passengerPhone, Integer quantity, List<String> seats) {
			holdCalls++;
			return delegate.hold(userId, tripId, passengerName, passengerPhone, quantity, seats);
		}

		@Override
		public PaymentHold holdWithoutPayment(long userId, long tripId, String passengerName, String passengerPhone, Integer quantity, List<String> seats) {
			holdWithoutPaymentCalls++;
			return delegate.holdWithoutPayment(userId, tripId, passengerName, passengerPhone, quantity, seats);
		}

		@Override
		@SuppressWarnings("deprecation")
		public Booking bookLegacy(long userId, long tripId, String passengerName, String passengerPhone, Integer quantity, List<String> seats) {
			bookLegacyCalls++;
			return delegate.bookLegacy(userId, tripId, passengerName, passengerPhone, quantity, seats);
		}

		@Override
		public void settlePayment(String txnId, PaymentOutcome outcome) {
			settlePaymentCalls++;
			lastSettleTxnId = txnId;
			lastSettleOutcome = outcome;
			delegate.settlePayment(txnId, outcome);
		}

		@Override
		public Booking settleWithoutPayment(long bookingId, PaymentOutcome outcome) {
			settleWithoutPaymentCalls++;
			lastInstantOutcome = outcome;
			return delegate.settleWithoutPayment(bookingId, outcome);
		}

		@Override public Booking get(long userId, boolean admin, long bookingId) { return delegate.get(userId, admin, bookingId); }
		@Override public List<Booking> history(QWordPtr totalBookings, long userId, Long pageIndex, Long pageSize) { return delegate.history(totalBookings, userId, pageIndex, pageSize); }
		@Override public List<Booking> adminSearch(QWordPtr totalBookings, Long userId, Long tripId, BookingStatus status, Long pageIndex, Long pageSize) { return delegate.adminSearch(totalBookings, userId, tripId, status, pageIndex, pageSize); }
		@Override public Booking cancel(long userId, boolean admin, long bookingId) { return delegate.cancel(userId, admin, bookingId); }
		@Override public int sweepExpiredHolds() { return delegate.sweepExpiredHolds(); }
	}

	private static final class DynamicTripPublicViewRepository implements ITripPublicViewRepository {
		private final InMemoryTripRepository trips;
		private final InMemoryRouteRepository routes;
		private final InMemoryLocationRepository locations;
		private final InMemoryVehicleRepository vehicles;
		private final InMemoryOperatorRepository operators;

		DynamicTripPublicViewRepository(
			InMemoryTripRepository trips,
			InMemoryRouteRepository routes,
			InMemoryLocationRepository locations,
			InMemoryVehicleRepository vehicles,
			InMemoryOperatorRepository operators
		) {
			this.trips = trips;
			this.routes = routes;
			this.locations = locations;
			this.vehicles = vehicles;
			this.operators = operators;
		}

		@Override
		public List<TripPublicView> getMany(List<Long> tripIds) {
			List<TripPublicView> views = new ArrayList<>();
			for (Long id : tripIds) {
				trips.get(id).ifPresent(trip -> {
					Route route = routes.get(trip.routeId()).orElseThrow();
					Location origin = locations.get(route.originId()).orElseThrow();
					Location destination = locations.get(route.destinationId()).orElseThrow();
					Vehicle vehicle = vehicles.get(trip.vehicleId()).orElseThrow();
					Operator operator = operators.get(vehicle.operatorId()).orElseThrow();
					views.add(new TripPublicView(
						trip,
						origin.name(),
						destination.name(),
						route.estimatedDurationMinutes(),
						vehicle.vehicleType(),
						vehicle.seatCapacity(),
						operator.name()
					));
				});
			}
			return views;
		}

		@Override
		public List<Long> searchIds(Long originId, Long destinationId, Long departureFrom, Long departureTo) {
			List<Long> ids = new ArrayList<>();
			for (Trip trip : trips.adminSearch(null, null, departureFrom, departureTo)) {
				Route route = routes.get(trip.routeId()).orElse(null);
				if (route == null) {
					continue;
				}
				if (originId != null && route.originId() != originId) {
					continue;
				}
				if (destinationId != null && route.destinationId() != destinationId) {
					continue;
				}
				ids.add(trip.id());
			}
			return ids;
		}
	}
}
