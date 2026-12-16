package dev.busbooking;

import dev.busbooking.api.AuthenticationMiddleware;
import dev.busbooking.api.BusBookingAPI;
import dev.busbooking.api.controllers.AdminResourceController;
import dev.busbooking.api.controllers.AuthController;
import dev.busbooking.api.controllers.BookingController;
import dev.busbooking.api.controllers.PaymentController;
import dev.busbooking.api.controllers.TripController;
import dev.busbooking.api.dto.ResponseMapper;
import dev.busbooking.composition.ApplicationConfig;
import dev.busbooking.composition.HibernateRuntime;
import dev.busbooking.composition.RedisRuntime;
import dev.busbooking.composition.Repeater;
import dev.busbooking.impl.repos.cached.TripCacheInvalidationQueue;
import dev.busbooking.impl.externals.AsyncVerificationMailer;
import dev.busbooking.impl.externals.ConsoleVerificationMailer;
import dev.busbooking.impl.externals.EnriquePaymentServiceProvider;
import dev.busbooking.impl.externals.FakePaymentServiceProvider;
import dev.busbooking.impl.externals.SmtpVerificationMailer;
import dev.busbooking.impl.repos.cached.CacheTicketingBookingRepository;
import dev.busbooking.impl.repos.cached.CacheTicketingTripRepository;
import dev.busbooking.impl.repos.cached.CachedTripPublicViewRepository;
import dev.busbooking.impl.repos.durable.JPABookingRepository;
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
import dev.busbooking.impl.security.HmacWebhookSignatures;
import dev.busbooking.impl.security.Pbkdf2PasswordHasher;
import dev.busbooking.impl.services.AuthService;
import dev.busbooking.impl.services.BookingService;
import dev.busbooking.impl.services.RefundIssuer;
import dev.busbooking.impl.services.LocationService;
import dev.busbooking.impl.services.OperatorService;
import dev.busbooking.impl.services.RouteService;
import dev.busbooking.impl.services.TripService;
import dev.busbooking.impl.services.UserService;
import dev.busbooking.impl.services.VehicleService;
import dev.busbooking.impl.toolkit.HibernateToolkit;
import dev.busbooking.domain.externals.IPaymentServiceProvider;
import dev.busbooking.domain.externals.IVerificationMailer;
import dev.busbooking.domain.repos.durable.IBookingRepository;
import dev.busbooking.domain.repos.durable.ITripPublicViewRepository;
import dev.busbooking.domain.repos.durable.ITripRepository;
import dev.busbooking.utils.Snowflake;
import io.javalin.Javalin;

/**
 * (C) 2026 gkvndev, All rights reserved.
 * Originally from Patchouli Engine (dev.gkvn.patchouli), the author's personal project.
 * Do not use, copy or redistribute outside of this project without permission.
 */
public class Main {
	public static void main(String[] args) throws Exception {
		long time = System.currentTimeMillis();
		if (Runtime.version().feature() < 24) {
			throw new IllegalStateException("This artifact is corrupted; it should have been built with Java 25!!");
		}
		System.out.println("[system] " + ApplicationConfig.getIdentifier() + " - Starting services and subsystems...");
		
		System.out.println("[system] Loading configurations...");
		ApplicationConfig config = ApplicationConfig.get();
		if (config.getServerPort() < 1 || config.getServerPort() > 65_535) {
			throw new IllegalArgumentException("SERVER_PORT must be between 1 and 65535");
		}
		if (config.getInstanceId() < 0 || config.getInstanceId() > Snowflake.MAX_INSTANCE_ID) {
			throw new IllegalArgumentException("INSTANCE_ID is required, between 0 and " + Snowflake.MAX_INSTANCE_ID);
		}
		config.validateMailConfig();
		System.out.println("[system] Javalin server bind port is: " + config.getServerPort());
		
		System.out.println("[system] Starting services...");
		Snowflake.configureGlobal(new Snowflake(config.getInstanceId()));
		HibernateRuntime hibernate = new HibernateRuntime();
		RedisRuntime redis = null;
		AsyncVerificationMailer asyncMailer = null;
		Repeater repeater = null;
		try {
			var hibernateToolkit = new HibernateToolkit(hibernate.getEntityManagerFactory());
			var redisClient = (redis = new RedisRuntime(config)).client();
			
			// data layer
			var locationRepo = new JPALocationRepository(hibernateToolkit);
			var operatorRepo = new JPAOperatorRepository(hibernateToolkit);
			var routeRepo = new JPARouteRepository(hibernateToolkit);
			var vehicleRepo = new JPAVehicleRepository(hibernateToolkit);
			var userRepo = new JPAUserRepository(hibernateToolkit);
			var ledgerRepo = new JPAPaymentLedgerRepository(hibernateToolkit);
			ITripRepository tripRepo = new JPATripRepository(hibernateToolkit);
			IBookingRepository bookingRepo = new JPABookingRepository(hibernateToolkit);
			ITripPublicViewRepository tripViewRepo = new JPATripPublicViewRepository(hibernateToolkit);
			TripCacheInvalidationQueue cacheInvalidation = null;
			if (config.isTripCacheEnabled()) {
				// dud
				cacheInvalidation = new TripCacheInvalidationQueue(config, redisClient);
				tripRepo = new CacheTicketingTripRepository(tripRepo, cacheInvalidation);
				bookingRepo = new CacheTicketingBookingRepository(bookingRepo, cacheInvalidation);
				tripViewRepo = new CachedTripPublicViewRepository(config, redisClient, tripViewRepo);
			}
			System.out.println("[system] Trip cache is " + (config.isTripCacheEnabled() ? "ON" : "OFF"));
			
			// business layer
			var locationService = new LocationService(locationRepo);
			var operatorService = new OperatorService(operatorRepo);
			var routeService = new RouteService(routeRepo, locationRepo);
			var vehicleService = new VehicleService(vehicleRepo, operatorRepo);
			var tripService = new TripService(config, tripRepo, tripViewRepo, routeRepo, vehicleRepo, ledgerRepo);
			IPaymentServiceProvider psp;
			if (config.isPspStubEnabled()) {
				psp = new FakePaymentServiceProvider("example.com");
				System.out.println("[system] PSP is the in-process stub");
			} else {
				psp = new EnriquePaymentServiceProvider(config.getPspBaseUrl());
				System.out.println("[system] PSP is Enrique (" + config.getPspBaseUrl() + ")");
			}
			var bookingService = new BookingService(
				config, hibernateToolkit, bookingRepo, tripRepo, userRepo, ledgerRepo, psp
			);
			var refundIssuer = new RefundIssuer(ledgerRepo, psp);
			IVerificationMailer mailer;
			if (config.isSmtpEnabled()) {
				asyncMailer = new AsyncVerificationMailer(new SmtpVerificationMailer(config), config);
				mailer = asyncMailer;
				System.out.println("[system] Verification mailer is SMTP (" + config.getSmtpHost() + ":" + config.getSmtpPort() + ")");
			} else {
				mailer = new ConsoleVerificationMailer();
				System.out.println("[system] Verification mailer is CONSOLE");
			}
			var authService = new AuthService(
				config,
				userRepo,
				new PendingVerificationRepository(redisClient),
				new HmacVerificationCodes(config.getEmailOtpSecret()),
				mailer,
				new Pbkdf2PasswordHasher(config.getPasswordHashIterations()),
				new HmacJwtTokens(config.getJwtSecret(), config.getJwtIssuer(), config.getJwtTtlSeconds())
			);
			var userService = new UserService(userRepo);
			boolean superAdminCreated = authService.bootstrapSuperAdmin(
				config.getBootstrapSuperAdminEmail(), config.getBootstrapSuperAdminPassword(),
				config.getBootstrapSuperAdminFullName(), config.getBootstrapSuperAdminPhone()
			);
			if (superAdminCreated) {
				System.out.println("[system] Created the first SUPER_ADMIN: " + config.getBootstrapSuperAdminEmail());
			}
			var mapper = new ResponseMapper(locationService, operatorService, tripService);
			// i give up, do it yourself
			BusBookingAPI api = new BusBookingAPI(
				new AuthenticationMiddleware(authService),
				new AuthController(authService, userService),
				new TripController(tripService),
				new BookingController(config, bookingService, mapper),
				new AdminResourceController(locationService, operatorService, routeService, vehicleService, mapper),
				new PaymentController(bookingService, new HmacWebhookSignatures(config.getPspWebhookSecret()))
			);
			Javalin application = api.start(config.getServerHost(), config.getServerPort());
			
			// periodic jobs, after the server is up
			repeater = new Repeater();
			repeater.repeatEvery("hold-sweeper", config.getHoldSweepIntervalSeconds() * 1000L, () -> {
				int swept = bookingService.sweepExpiredHolds();
				if (swept > 0) {
					System.out.println("[repeater] hold-sweeper released " + swept + " expired hold(s)");
				}
			});
			repeater.repeatEvery("refund-issuer", config.getRefundIssueIntervalMs(), () -> {
				int issued = refundIssuer.issuePending();
				if (issued > 0) {
					System.out.println("[repeater] refund-issuer handed " + issued + " refund(s) to the PSP");
				}
			});
			if (!config.isPreservePhase1TripStatus()) { // intentionally break the app to fit into phase 1 stupid decisions, f my life
				repeater.repeatEvery("trip-status", config.getTripStatusTickIntervalSeconds() * 1000L, () -> {
					int moved[] = tripService.advanceTripStatuses();
					if (moved[0] > 0 || moved[1] > 0) {
						System.out.println("[repeater] trip-status started " + moved[0] + ", completed " + moved[1] + " trip(s)");
					}
				});
			} else {
				System.out.println("[system] Trip status ticker is OFF (phase 1 behaviour)");
			}
			
			try {
				registerShutdownHook(application, repeater, asyncMailer, cacheInvalidation, redis, hibernate);
			} catch (RuntimeException e) {
				application.stop();
				throw e;
			}
			System.out.println("[system] Ready! Subsystem and services started in " + (System.currentTimeMillis() - time) + "ms");
		} catch (Exception e) {
			if (repeater != null) { repeater.close(); }
			if (asyncMailer != null) { asyncMailer.close(); }
			if (redis != null) { redis.close(); }
			hibernate.close();
			throw e;
		}
	}
	
	static void registerShutdownHook(
		Javalin application, Repeater repeater, AsyncVerificationMailer asyncMailer, TripCacheInvalidationQueue cacheInvalidation,
		RedisRuntime redis, HibernateRuntime hibernate
	) {
		Runtime.getRuntime().addShutdownHook(new Thread(() -> {
			application.stop();
			// before the database, a sweep in flight is mid transaction
			repeater.close();
			if (asyncMailer != null) {
				asyncMailer.close();
			}
			// last flush
			if (cacheInvalidation != null) {
				cacheInvalidation.close();
			}
			redis.close();
			hibernate.close();
		}, "busbooker-shutdown"));
	}
}
