package dev.busbooking.integration;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.Assumptions;

import dev.busbooking.composition.ApplicationConfig;
import dev.busbooking.composition.HibernateRuntime;
import dev.busbooking.composition.RedisRuntime;
import dev.busbooking.domain.consts.ActiveStatus;
import dev.busbooking.domain.consts.SeatsType;
import dev.busbooking.domain.consts.TripStatus;
import dev.busbooking.domain.consts.UserRole;
import dev.busbooking.domain.consts.VehicleStatus;
import dev.busbooking.domain.entities.Location;
import dev.busbooking.domain.entities.Operator;
import dev.busbooking.domain.entities.Route;
import dev.busbooking.domain.entities.SeatSet;
import dev.busbooking.domain.entities.Trip;
import dev.busbooking.domain.entities.User;
import dev.busbooking.domain.entities.Vehicle;
import dev.busbooking.domain.settings.IAuthSettings;
import dev.busbooking.domain.settings.IBookingSettings;
import dev.busbooking.domain.settings.ITripCacheSettings;
import dev.busbooking.domain.settings.ITripSettings;
import dev.busbooking.impl.repos.durable.JPALocationRepository;
import dev.busbooking.impl.repos.durable.JPAOperatorRepository;
import dev.busbooking.impl.repos.durable.JPARouteRepository;
import dev.busbooking.impl.repos.durable.JPATripRepository;
import dev.busbooking.impl.repos.durable.JPAUserRepository;
import dev.busbooking.impl.repos.durable.JPAVehicleRepository;
import dev.busbooking.impl.toolkit.HibernateToolkit;
import dev.busbooking.impl.toolkit.RedisDict;
import dev.busbooking.utils.Snowflake;
import jakarta.persistence.EntityManager;
import redis.clients.jedis.RedisClient;

public final class IntegrationTestSupport {
	private IntegrationTestSupport() {}

	public static void ensureSnowflake() {
		if (Snowflake.get() == null) {
			Snowflake.configureGlobal(new Snowflake(0));
		}
	}

	public static String newTag() {
		return "it_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
	}

	public static HibernateRuntime requirePostgres() {
		ensureSnowflake();
		TestApplicationConfig config = new TestApplicationConfig();
		String currentDb = probeDatabaseName(config);
		Assumptions.assumeTrue(
			isSafeTestDatabase(currentDb),
			"Refusing to run integration tests on non-test database '" + currentDb
				+ "'. Point TEST_DB_URL to a *_test database or set TEST_DB_ALLOW_ANY=true."
		);

		ApplicationConfig.setGlobal(config);
		HibernateRuntime runtime = new HibernateRuntime();

		try (EntityManager em = runtime.getEntityManagerFactory().createEntityManager()) {
			String activeDb = String.valueOf(em.createNativeQuery("SELECT current_database()").getSingleResult());
			if (!isSafeTestDatabase(activeDb)) {
				runtime.close();
				Assumptions.assumeTrue(false, "Refusing to run integration tests on non-test database '" + activeDb + "'");
			}
		} catch (RuntimeException e) {
			runtime.close();
			throw e;
		}
		return runtime;
	}

	public static HibernateToolkit toolkit(HibernateRuntime runtime) {
		return new HibernateToolkit(runtime.getEntityManagerFactory());
	}

	public static RedisRuntime requireRedis() {
		ensureSnowflake();
		TestApplicationConfig config = new TestApplicationConfig();
		try {
			return new RedisRuntime(config);
		} catch (RuntimeException e) {
			Assumptions.assumeTrue(
				false,
				"Redis test server unavailable at " + config.getRedisHost() + ":" + config.getRedisPort() + ": " + e.getMessage()
			);
			throw e;
		}
	}

	public static boolean supportsRedis84ConditionalCommands(RedisClient client) {
		String probeId = UUID.randomUUID().toString();
		String prefix = "janitor:it:probe";
		RedisDict<String> dict = new RedisDict<>(client, prefix, String.class);
		try {
			dict.put(probeId, "v1", Duration.ofSeconds(10));
			boolean renewed = dict.renewIfEquals(probeId, "v1", Duration.ofSeconds(10));
			boolean removed = dict.removeIfEquals(probeId, "v1");
			return renewed && removed;
		} catch (RuntimeException e) {
			try {
				client.del(prefix + ":" + probeId);
			} catch (RuntimeException ignored) {
			}
			return false;
		}
	}

	public static User seedUser(
		JPAUserRepository repo,
		CleanupTracker tracker,
		String tag,
		String prefix,
		UserRole role,
		boolean verified
	) {
		long now = System.currentTimeMillis();
		User created = repo.create(new User(
			Snowflake.get().nextId(),
			"User " + prefix + " " + tag,
			prefix + "_" + tag + "@example.com",
			"pbkdf2$1000$c2FsdA==$aGFzaA==",
			"0901234567",
			role,
			ActiveStatus.ACTIVE,
			verified,
			now,
			now
		));
		tracker.trackUser(created.id());
		return created;
	}

	public static Location seedLocation(
		JPALocationRepository repo,
		CleanupTracker tracker,
		String name,
		String province,
		String address
	) {
		Location created = repo.create(new Location(Snowflake.get().nextId(), name, province, address));
		tracker.trackLocation(created.id());
		return created;
	}

	public static Operator seedOperator(
		JPAOperatorRepository repo,
		CleanupTracker tracker,
		String tag,
		String name
	) {
		Operator created = repo.create(new Operator(
			Snowflake.get().nextId(),
			name,
			"Address " + tag,
			"0901234567",
			"op_" + tag + "_" + Snowflake.get().nextId() + "@example.com",
			ActiveStatus.ACTIVE,
			System.currentTimeMillis()
		));
		tracker.trackOperator(created.id());
		return created;
	}

	public static Route seedRoute(
		JPARouteRepository repo,
		CleanupTracker tracker,
		long originId,
		long destinationId
	) {
		Route created = repo.create(new Route(
			Snowflake.get().nextId(),
			originId,
			destinationId,
			120,
			ActiveStatus.ACTIVE
		));
		tracker.trackRoute(created.id());
		return created;
	}

	public static Vehicle seedVehicle(
		JPAVehicleRepository repo,
		CleanupTracker tracker,
		String tag,
		long operatorId,
		int capacity,
		List<String> seatLabels
	) {
		String plate = ("IT-" + tag.substring(3, Math.min(11, tag.length())) + "-" + (Snowflake.get().nextId() % 1000)).toUpperCase();
		Vehicle created = repo.create(new Vehicle(
			Snowflake.get().nextId(),
			operatorId,
			plate,
			"Sleeper",
			capacity,
			seatLabels,
			VehicleStatus.ACTIVE,
			System.currentTimeMillis()
		));
		tracker.trackVehicle(created.id());
		return created;
	}

	public static Trip seedTrip(
		JPATripRepository repo,
		CleanupTracker tracker,
		long routeId,
		long vehicleId,
		SeatsType seatsType,
		int totalSeats,
		List<String> seatNames
	) {
		long now = System.currentTimeMillis();
		long dep = now + 3 * 60 * 60_000L;
		Trip created = repo.create(new Trip(
			Snowflake.get().nextId(),
			routeId,
			vehicleId,
			dep,
			dep + 2 * 60 * 60_000L,
			150_000L,
			seatsType,
			TripStatus.SCHEDULED,
			now,
			15,
			totalSeats,
			seatNames,
			0,
			SeatSet.EMPTY
		));
		tracker.trackTrip(created.id());
		return created;
	}

	public static IntegrationSettings defaultSettings() {
		return new IntegrationSettings();
	}

	private static String probeDatabaseName(TestApplicationConfig config) {
		DriverManager.setLoginTimeout(3);
		try (Connection conn = DriverManager.getConnection(
			config.getDatabaseUrl(),
			config.getDatabaseUsername(),
			config.getDatabasePassword()
		);
			Statement stmt = conn.createStatement();
			ResultSet rs = stmt.executeQuery("SELECT current_database()")
		) {
			if (rs.next()) {
				return rs.getString(1);
			}
			return "";
		} catch (SQLException e) {
			Assumptions.assumeTrue(
				false,
				"PostgreSQL test database unavailable at " + config.getDatabaseUrl() + ": " + e.getMessage()
			);
			return "";
		}
	}

	private static boolean isSafeTestDatabase(String databaseName) {
		if (databaseName != null && databaseName.endsWith("_test")) {
			return true;
		}
		String allowAny = System.getenv("TEST_DB_ALLOW_ANY");
		return allowAny != null && allowAny.trim().equalsIgnoreCase("true");
	}

	private static String firstNonBlankEnv(String... names) {
		for (String name : names) {
			String value = System.getenv(name);
			if (value != null && !value.isBlank()) {
				return value.trim();
			}
		}
		return null;
	}

	private static String extractDatabaseName(String jdbcUrl, String fallback) {
		int slash = jdbcUrl.lastIndexOf('/');
		if (slash < 0 || slash == jdbcUrl.length() - 1) {
			return fallback;
		}
		String tail = jdbcUrl.substring(slash + 1);
		int query = tail.indexOf('?');
		return query >= 0 ? tail.substring(0, query) : tail;
	}

	private static final class TestApplicationConfig extends ApplicationConfig {
		private final String testDbUrl;
		private final String testDbName;
		private final String testDbUser;
		private final String testDbPassword;
		private final String testRedisUrl;
		private final String testRedisHost;
		private final int testRedisPort;

		TestApplicationConfig() {
			String envUrl = firstNonBlankEnv("TEST_DB_URL");
			if (envUrl != null) {
				this.testDbUrl = envUrl;
				this.testDbName = extractDatabaseName(envUrl, super.getDatabaseName());
			} else {
				this.testDbUrl = super.getDatabaseUrl();
				this.testDbName = super.getDatabaseName();
			}
			String envUser = firstNonBlankEnv("TEST_DB_USER", "TEST_DB_USERNAME");
			this.testDbUser = envUser != null ? envUser : super.getDatabaseUsername();
			String envPass = firstNonBlankEnv("TEST_DB_PASSWORD");
			this.testDbPassword = envPass != null ? envPass : super.getDatabasePassword();

			String envRedisUrl = firstNonBlankEnv("TEST_REDIS_URL");
			String envRedisHost = firstNonBlankEnv("TEST_REDIS_HOST");
			String envRedisPort = firstNonBlankEnv("TEST_REDIS_PORT");
			if (envRedisUrl != null) {
				this.testRedisUrl = envRedisUrl;
			} else if (envRedisHost != null || envRedisPort != null) {
				this.testRedisUrl = "";
			} else {
				this.testRedisUrl = super.getRedisUrl();
			}
			this.testRedisHost = envRedisHost != null ? envRedisHost : super.getRedisHost();
			this.testRedisPort = envRedisPort != null ? Integer.parseInt(envRedisPort) : super.getRedisPort();
		}

		@Override public String getDatabaseUrl() { return testDbUrl; }
		@Override public String getDatabaseName() { return testDbName; }
		@Override public String getDatabaseUsername() { return testDbUser; }
		@Override public String getDatabasePassword() { return testDbPassword; }
		@Override public int getDatabaseConnectionTimeoutMs() { return 3_000; }
		@Override public int getDatabasePoolMinimumIdle() { return 1; }
		@Override public int getDatabasePoolMaximumSize() { return 8; }
		@Override public String getRedisUrl() { return testRedisUrl; }
		@Override public String getRedisHost() { return testRedisHost; }
		@Override public int getRedisPort() { return testRedisPort; }
		@Override public int getRedisConnectionTimeoutMs() { return 2_000; }
		@Override public int getRedisSocketTimeoutMs() { return 2_000; }
		@Override public int getRedisPoolMinimumIdle() { return 1; }
		@Override public int getRedisPoolMaximumIdle() { return 8; }
		@Override public int getRedisPoolMaximumTotal() { return 8; }
	}

	public static final class IntegrationSettings implements IAuthSettings, ITripSettings, IBookingSettings, ITripCacheSettings {
		public int verificationCodeTtlSeconds = 600;
		public int verificationMaxAttempts = 3;
		public int verificationResendCooldownSeconds = 60;
		public int defaultBookingCutoffMinutes = 15;
		public int minBookingCutoffMinutes = 10;
		public int minSellableSeats = 1;
		public int tripCompletionBufferMinutes = 60;
		public int maxSeatsPerBooking = 6;
		public int paymentHoldTtlSeconds = 900;
		public int pspIntentTtlSeconds = 600;
		public int holdSweepIntervalSeconds = 30;
		public int tripCacheLeaseTtlMs = 2_000;
		public int tripCacheWaitTimeoutMs = 2_000;
		public int tripCacheWaitPollMs = 25;
		public int tripCacheTtlSeconds = 60;
		public int tripCacheFlushWindowMs = 50;
		public int tripCacheFlushBatchSize = 100;
		public int tripCachePremiumSpinMs = 300;
		public boolean searchIdCacheEnabled = true;

		@Override public int getVerificationCodeTtlSeconds() { return verificationCodeTtlSeconds; }
		@Override public int getVerificationMaxAttempts() { return verificationMaxAttempts; }
		@Override public int getVerificationResendCooldownSeconds() { return verificationResendCooldownSeconds; }
		@Override public int getDefaultBookingCutoffMinutes() { return defaultBookingCutoffMinutes; }
		@Override public int getMinBookingCutoffMinutes() { return minBookingCutoffMinutes; }
		@Override public int getMinSellableSeats() { return minSellableSeats; }
		@Override public int getTripCompletionBufferMinutes() { return tripCompletionBufferMinutes; }
		@Override public int getMaxSeatsPerBooking() { return maxSeatsPerBooking; }
		@Override public int getPaymentHoldTtlSeconds() { return paymentHoldTtlSeconds; }
		@Override public int getPspIntentTtlSeconds() { return pspIntentTtlSeconds; }
		@Override public int getHoldSweepIntervalSeconds() { return holdSweepIntervalSeconds; }
		@Override public int getTripCacheLeaseTtlMs() { return tripCacheLeaseTtlMs; }
		@Override public int getTripCacheWaitTimeoutMs() { return tripCacheWaitTimeoutMs; }
		@Override public int getTripCacheWaitPollMs() { return tripCacheWaitPollMs; }
		@Override public int getTripCacheTtlSeconds() { return tripCacheTtlSeconds; }
		@Override public int getTripCacheFlushWindowMs() { return tripCacheFlushWindowMs; }
		@Override public int getTripCacheFlushBatchSize() { return tripCacheFlushBatchSize; }
		@Override public int getTripCachePremiumSpinMs() { return tripCachePremiumSpinMs; }
		@Override public boolean isSearchIdCacheEnabled() { return searchIdCacheEnabled; }
	}

	public static final class CleanupTracker {
		private final Set<Long> ledgerIds = new LinkedHashSet<>();
		private final Set<Long> bookingIds = new LinkedHashSet<>();
		private final Set<Long> tripIds = new LinkedHashSet<>();
		private final Set<Long> vehicleIds = new LinkedHashSet<>();
		private final Set<Long> operatorIds = new LinkedHashSet<>();
		private final Set<Long> routeIds = new LinkedHashSet<>();
		private final Set<Long> locationIds = new LinkedHashSet<>();
		private final Set<Long> userIds = new LinkedHashSet<>();
		private final Set<String> redisKeys = new LinkedHashSet<>();

		public void trackLedger(long id) { ledgerIds.add(id); }
		public void trackBooking(long id) { bookingIds.add(id); }
		public void trackTrip(long id) { tripIds.add(id); }
		public void trackVehicle(long id) { vehicleIds.add(id); }
		public void trackOperator(long id) { operatorIds.add(id); }
		public void trackRoute(long id) { routeIds.add(id); }
		public void trackLocation(long id) { locationIds.add(id); }
		public void trackUser(long id) { userIds.add(id); }
		public void trackRedisKey(String key) { redisKeys.add(key); }

		public void cleanupPostgres(HibernateToolkit db) {
			if (db == null) {
				return;
			}
			db.transact(em -> {
				Set<Long> allBookingIds = new LinkedHashSet<>(bookingIds);
				if (!tripIds.isEmpty()) {
					allBookingIds.addAll(selectIds(em, "SELECT booking_id FROM bookings WHERE trip_id IN :ids", tripIds));
				}
				if (!userIds.isEmpty()) {
					allBookingIds.addAll(selectIds(em, "SELECT booking_id FROM bookings WHERE user_id IN :ids", userIds));
				}
				deleteByIds(em, "DELETE FROM payment_ledger WHERE ledger_id IN :ids", ledgerIds);
				deleteByIds(em, "DELETE FROM payment_ledger WHERE booking_id IN :ids", allBookingIds);
				deleteByIds(em, "DELETE FROM bookings WHERE booking_id IN :ids", allBookingIds);

				Set<Long> allTripIds = new LinkedHashSet<>(tripIds);
				if (!routeIds.isEmpty()) {
					allTripIds.addAll(selectIds(em, "SELECT trip_id FROM trips WHERE route_id IN :ids", routeIds));
				}
				if (!vehicleIds.isEmpty()) {
					allTripIds.addAll(selectIds(em, "SELECT trip_id FROM trips WHERE vehicle_id IN :ids", vehicleIds));
				}
				deleteByIds(em, "DELETE FROM trips WHERE trip_id IN :ids", allTripIds);

				Set<Long> allVehicleIds = new LinkedHashSet<>(vehicleIds);
				if (!operatorIds.isEmpty()) {
					allVehicleIds.addAll(selectIds(em, "SELECT vehicle_id FROM vehicles WHERE operator_id IN :ids", operatorIds));
				}
				deleteByIds(em, "DELETE FROM vehicles WHERE vehicle_id IN :ids", allVehicleIds);
				deleteByIds(em, "DELETE FROM operators WHERE operator_id IN :ids", operatorIds);
				deleteByIds(em, "DELETE FROM routes WHERE route_id IN :ids", routeIds);
				deleteByIds(em, "DELETE FROM locations WHERE location_id IN :ids", locationIds);
				deleteByIds(em, "DELETE FROM users WHERE user_id IN :ids", userIds);
				return null;
			});
		}

		public void cleanupRedis(RedisClient client) {
			if (client == null || redisKeys.isEmpty()) {
				return;
			}
			client.del(redisKeys.toArray(new String[0]));
		}

		private static List<Long> selectIds(EntityManager em, String sql, Collection<Long> ids) {
			List<?> rows = em.createNativeQuery(sql).setParameter("ids", ids).getResultList();
			List<Long> result = new ArrayList<>(rows.size());
			for (Object row : rows) {
				result.add(((Number) row).longValue());
			}
			return result;
		}

		private static void deleteByIds(EntityManager em, String sql, Collection<Long> ids) {
			if (!ids.isEmpty()) {
				em.createNativeQuery(sql).setParameter("ids", ids).executeUpdate();
			}
		}
	}
}
