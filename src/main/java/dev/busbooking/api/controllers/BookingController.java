package dev.busbooking.api.controllers;

import dev.busbooking.api.APIUtils;
import dev.busbooking.api.Access;
import dev.busbooking.api.dto.ResponseMapper;
import dev.busbooking.api.dto.inbound.BookingRequest;
import dev.busbooking.domain.consts.BookingStatus;
import dev.busbooking.domain.consts.PaymentOutcome;
import dev.busbooking.domain.consts.ServiceFailure;
import dev.busbooking.domain.entities.Booking;
import dev.busbooking.domain.services.IBookingService;
import dev.busbooking.domain.services.ServiceException;
import dev.busbooking.domain.settings.IApiSettings;
import dev.busbooking.domain.services.IAuthService.Principal;
import dev.busbooking.domain.services.IBookingService.PaymentHold;
import dev.busbooking.utils.QWordPtr;
import io.javalin.http.Context;
import io.javalin.http.HttpStatus;
import io.javalin.router.JavalinDefaultRoutingApi;

// bookings for the logged in user, plus the admin list
public class BookingController {
	private final IBookingService bookingService;
	private final ResponseMapper mapper;
	private final IApiSettings settings;
	
	public BookingController(IApiSettings settings, IBookingService bookingService, ResponseMapper mapper) {
		this.bookingService = bookingService;
		this.mapper = mapper;
		this.settings = settings;
	}
	
	public void registerRoutes(JavalinDefaultRoutingApi router) {
		router.get("/api/bookings/{bookingId}", this::get, Access.LOGGED_IN);
		router.delete("/api/bookings/{bookingId}", this::cancel, Access.LOGGED_IN);
		router.get("/api/users/me/bookings", this::history, Access.USER);
		router.post("/api/v2/bookings", this::create, Access.USER);
		// DEPRECATED: this is FOR PHASE 1 BACKWARDS COMPATIBLITY
		if (this.settings.isApiV1Enabled()) {
			router.post("/api/bookings", this::legacyCreate, Access.USER);
		} else {
			router.post("/api/bookings", _ -> {
				throw ServiceException.failed(ServiceFailure.GONE, "Legacy booking is disabled on this server, use POST /api/v2/bookings");
			}, Access.PUBLIC);
		}
		router.get("/api/admin/bookings", this::adminList, Access.ADMIN);
	}
	
	// phase 2 proper behavior: a hold + the gateway link
	// add ?instantly to pay instantly without the gateway
	public void create(Context ctx) {
		Principal principal = APIUtils.principal(ctx);
		BookingRequest request = APIUtils.body(ctx, BookingRequest.class);
		long tripId = APIUtils.parseId(request.tripId(), "tripId");
		ctx.status(HttpStatus.CREATED);
		// skip the gateway, the hold is """"paid"""" on the spot
		if (this.settings.isInstantPayPathEnabled() && ctx.queryParam("instantly") != null) {
			// this wont call the PSP, at all
			PaymentHold hold = this.bookingService.holdWithoutPayment(
				principal.userId(), tripId, 
				request.passengerName(), request.passengerPhone(), 
				request.quantity(), request.seats()
			);
			Booking settled = this.bookingService.settleWithoutPayment(hold.booking().id(), PaymentOutcome.APPROVED);
			ctx.json(this.mapper.booking(settled, null));
			return;
		}
		// the normal paying pipeline
		PaymentHold hold = this.bookingService.hold(
			principal.userId(), tripId, 
			request.passengerName(), request.passengerPhone(), 
			request.quantity(), request.seats()
		);
		ctx.json(this.mapper.booking(hold.booking(), hold.paymentUrl()));
	}
	
	// phase 1 behaviour: instant bookin, either ret CONFIRMED or 409
	@Deprecated(since = "Phase 2")
	public void legacyCreate(Context ctx) {
		Principal principal = APIUtils.principal(ctx);
		BookingRequest request = APIUtils.body(ctx, BookingRequest.class);
		long tripId = APIUtils.parseId(request.tripId(), "tripId");
		ctx.status(HttpStatus.CREATED);
		// no hold, no payment, from mouth straight to rectum, infinite money hack
		Booking booking = this.bookingService.bookLegacy(
			principal.userId(), tripId, 
			request.passengerName(), request.passengerPhone(), 
			request.quantity(), request.seats()
		);
		ctx.json(this.mapper.booking(booking, null));
	}
	
	public void get(Context ctx) {
		Principal principal = APIUtils.principal(ctx);
		Booking booking = this.bookingService.get(principal.userId(), principal.isAdmin(), APIUtils.pathId(ctx, "bookingId"));
		ctx.json(this.mapper.booking(booking, null));
	}
	
	// phase 1 DELETE is a cancel, a hold is dropped, a paid one cancelled and
	// put in in the refund queue right away, piles up and issuing over time
	public void cancel(Context ctx) {
		Principal principal = APIUtils.principal(ctx);
		Booking booking = this.bookingService.cancel(principal.userId(), principal.isAdmin(), APIUtils.pathId(ctx, "bookingId"));
		ctx.json(this.mapper.booking(booking, null));
	}
	
	// &page=PAGE&size=SIZE, optional like the trips search
	public void history(Context ctx) {
		Principal principal = APIUtils.principal(ctx);
		QWordPtr outTotal = new QWordPtr();
		ctx.json(this.mapper.history(this.bookingService.history(
			outTotal,
			principal.userId(),
			APIUtils.queryPageIndex(ctx),
			APIUtils.queryPageSize(ctx)
		)));
		APIUtils.headerTotalItems(ctx, outTotal);
	}

	// &page=PAGE&size=SIZE, optional like the trips search
	public void adminList(Context ctx) {
		QWordPtr outTotal = new QWordPtr();
		ctx.json(this.mapper.bookings(this.bookingService.adminSearch(
			outTotal,
			APIUtils.queryId(ctx, "userId"),
			APIUtils.queryId(ctx, "tripId"),
			APIUtils.queryEnum(ctx, "status", BookingStatus.class),
			APIUtils.queryPageIndex(ctx),
			APIUtils.queryPageSize(ctx)
		)));
		APIUtils.headerTotalItems(ctx, outTotal);
	}
}
