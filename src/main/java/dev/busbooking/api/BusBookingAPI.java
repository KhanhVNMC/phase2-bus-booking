package dev.busbooking.api;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;

import dev.busbooking.api.controllers.AdminResourceController;
import dev.busbooking.api.controllers.AuthController;
import dev.busbooking.api.controllers.BookingController;
import dev.busbooking.api.controllers.PaymentController;
import dev.busbooking.api.controllers.TripController;
import dev.busbooking.api.dto.outbound.ErrorResponse;
import dev.busbooking.domain.consts.ServiceFailure;
import dev.busbooking.domain.services.ServiceException;
import dev.busbooking.utils.Sputnik;
import com.fasterxml.jackson.module.blackbird.BlackbirdModule;

import io.javalin.Javalin;
import io.javalin.compression.CompressionStrategy;
import io.javalin.config.JavalinConfig;
import io.javalin.http.Context;
import io.javalin.http.HttpStatus;
import io.javalin.http.staticfiles.Location;
import io.javalin.json.JavalinJackson;

// PRESENTATION LAYER entry point
public class BusBookingAPI {
    private final AuthenticationMiddleware authentication;
    private final AuthController authController;
    private final AdminResourceController catalogController;
    private final TripController tripController;
    private final BookingController bookingController;
    private final PaymentController paymentController;

    public BusBookingAPI(
        AuthenticationMiddleware authentication, AuthController authController,
        TripController tripController, BookingController bookingController, AdminResourceController catalogController,
        PaymentController paymentController
    ) {
        this.authentication = authentication;
        this.authController = authController;
        this.catalogController = catalogController;
        this.tripController = tripController;
        this.bookingController = bookingController;
        this.paymentController = paymentController;
    }

    public void registerRoutes(JavalinConfig config) {
        config.concurrency.useVirtualThreads = true; // java 24+
        // Disable compression
        config.http.compressionStrategy = CompressionStrategy.NONE;
        // black birb
		config.jsonMapper(new JavalinJackson().updateMapper(mapper -> mapper.registerModule(new BlackbirdModule())));
		// test shit
		if (Files.isDirectory(Path.of("playground"))) {
			config.staticFiles.add("playground", Location.EXTERNAL);
		}
        config.routes.beforeMatched("/api/*", this.authentication.handler());
        config.routes.get("/api/health", this::handleHealth, Access.PUBLIC);
        config.routes.exception(Exception.class, (e, ctx) -> {
            System.err.println("ERROR: " + ctx.method() + " " + ctx.path() + " failed:");
            e.printStackTrace();
            this.writeError(ctx, HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL_ERROR", "Internal Server Error");
        });
        config.routes.error(404, ctx -> {
            String contentType = ctx.res().getContentType();
            if (contentType == null || !contentType.contains("json")) {
                this.writeError(ctx, HttpStatus.NOT_FOUND, "NOT_FOUND", "Endpoint not found");
            }
        });
        config.routes.exception(ServiceException.class, (e, ctx) -> {
            this.writeError(ctx, createStatusFrom(e.failure), e.failure.name(), e.getMessage());
        });
        this.authController.registerRoutes(config.routes);
        this.catalogController.registerRoutes(config.routes);
        this.tripController.registerRoutes(config.routes);
        this.bookingController.registerRoutes(config.routes);
        this.paymentController.registerRoutes(config.routes);
    }

    public void handleHealth(Context ctx) {
        ctx.status(HttpStatus.OK);
        ctx.json(java.util.Map.of("status", "UP"));
    }

    public Javalin start(String host, int port) {
        Javalin app = Javalin.create(this::registerRoutes);
        return app.start(host, port);
    }

    public void writeError(Context ctx, HttpStatus status, String error, String message) {
        ctx.status(status);
        ctx.json(new ErrorResponse(LocalDateTime.now(Sputnik.VIETNAM).withNano(0).toString(), status.getCode(), error, message, ctx.path(), null));
    }

	public static HttpStatus createStatusFrom(ServiceFailure failure) {
		switch (failure) {
			case BUSINESS_ERROR:
			case INVALID_VERIFICATION_CODE:
			case INVALID_REQUEST:
			case VALIDATION_ERROR: return HttpStatus.BAD_REQUEST;
			case UNAUTHORIZED: return HttpStatus.UNAUTHORIZED;
			case FORBIDDEN: return HttpStatus.FORBIDDEN;
			case NOT_FOUND: return HttpStatus.NOT_FOUND;
			case ROUTE_IN_USE:
			case ROUTE_ALREADY_EXISTS:
			case ROUTE_ENDPOINTS_LOCKED:
			case OPERATOR_IN_USE:
			case OPERATOR_ALREADY_EXISTS:
			case OPERATOR_INACTIVE:
			case VEHICLE_IN_USE:
			case VEHICLE_ALREADY_EXISTS:
			case VEHICLE_IDENTITY_LOCKED:
			case LOCATION_ALREADY_EXISTS:
			case EMAIL_ALREADY_EXISTS:
			case ACCOUNT_NOT_ELIGIBLE:
			case TRIP_CONFLICT:
			case TRIP_SALES_CLOSED:
			case INSUFFICIENT_SEATS:
			case CONFLICT: return HttpStatus.CONFLICT;
			case GONE: return HttpStatus.GONE;
			case RATE_LIMITED: return HttpStatus.TOO_MANY_REQUESTS;
			case UNAVAILABLE: return HttpStatus.SERVICE_UNAVAILABLE;
			default: return HttpStatus.INTERNAL_SERVER_ERROR;
		}
	}
}
