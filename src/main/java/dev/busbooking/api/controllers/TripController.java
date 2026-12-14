package dev.busbooking.api.controllers;

import java.util.ArrayList;
import java.util.List;

import dev.busbooking.api.APIUtils;
import dev.busbooking.api.Access;
import dev.busbooking.api.dto.ResponseMapper;
import dev.busbooking.api.dto.inbound.TripRequest;
import dev.busbooking.domain.Venera;
import dev.busbooking.domain.consts.TripStatus;
import dev.busbooking.domain.entities.Trip;
import dev.busbooking.domain.services.ITripService;
import dev.busbooking.utils.DWordPtr;
import io.javalin.http.Context;
import io.javalin.http.HttpStatus;
import io.javalin.router.JavalinDefaultRoutingApi;

public class TripController {
    private final ITripService tripService;

    // public trip reads (cached by redis) and the admin trip lifecycle
    public TripController(ITripService tripService) {
        this.tripService = tripService;
    }

    public void registerRoutes(JavalinDefaultRoutingApi router) {
        router.get("/api/trips", this::search, Access.PUBLIC);
        router.get("/api/trips/{tripId}", this::get, Access.PUBLIC);

        router.get("/api/admin/trips", this::adminList, Access.ADMIN);
        router.post("/api/admin/trips", this::create, Access.ADMIN);
        router.put("/api/admin/trips/{tripId}", this::update, Access.ADMIN);
        router.delete("/api/admin/trips/{tripId}", this::cancel, Access.ADMIN);
    }

    // ?originId=&destinationId=&departureDate=yyyy-MM-dd, all optional like phase 1
    // &page=PAGE&size=SIZE
    public void search(Context ctx) {
		long[] window = Venera.dayWindow(ctx.queryParam("departureDate"), "departureDate");
		DWordPtr outTotal = new DWordPtr();
		ctx.json(ResponseMapper.trips(tripService.searchPublic(outTotal,
			APIUtils.queryId(ctx, "originId"),
			APIUtils.queryId(ctx, "destinationId"),
			window == null ? null : window[0],
			window == null ? null : window[1],
			APIUtils.queryPageIndex(ctx), // optional, if nil return everything
			APIUtils.queryPageSize(ctx) // same thing
		)));
		APIUtils.headerTotalItems(ctx, outTotal);
	}

    public void get(Context ctx) {
        ctx.json(ResponseMapper.trip(tripService.getPublic(APIUtils.pathId(ctx, "tripId"))));
    }

    // Which trips match comes from the database; they are rendered through the views like the public side,
    // admin edits pass through the cache right away, so this is never stale on them
    public void adminList(Context ctx) {
        long[] window = Venera.dayWindow(ctx.queryParam("departureDate"), "departureDate");
        List<Trip> trips = tripService.adminSearch(
            APIUtils.queryId(ctx, "routeId"),
            APIUtils.queryEnum(ctx, "status", TripStatus.class),
            window == null ? null : window[0],
            window == null ? null : window[1]
        );
        List<Long> tripIds = new ArrayList<>();
        for (Trip trip : trips) {
            tripIds.add(trip.id());
        }
        ctx.json(ResponseMapper.trips(tripService.getPublicMany(tripIds)));
    }

    public void create(Context ctx) {
        TripRequest request = APIUtils.body(ctx, TripRequest.class);
        Trip trip = tripService.create(
            APIUtils.parseId(request.routeId(), "routeId"),
            APIUtils.parseId(request.vehicleId(), "vehicleId"),
            Venera.parseTime(request.departureTime(), "departureTime"),
            Venera.parseTime(request.arrivalTime(), "arrivalTime"),
            request.price(),
            request.seatsType(),
            request.totalSeats(),
            request.maskedSeatNames(),
            request.bookingCutoffMinutes()
        );
        ctx.status(HttpStatus.CREATED);
        ctx.json(ResponseMapper.trip(tripService.getPublic(trip.id())));
    }

    public void update(Context ctx) {
        long tripId = APIUtils.pathId(ctx, "tripId");
        TripRequest request = APIUtils.body(ctx, TripRequest.class);
        tripService.update(
            tripId,
            APIUtils.parseId(request.routeId(), "routeId"),
            APIUtils.parseId(request.vehicleId(), "vehicleId"),
            Venera.parseTime(request.departureTime(), "departureTime"),
            Venera.parseTime(request.arrivalTime(), "arrivalTime"),
            request.price(),
            request.seatsType(), request.totalSeats(),
            request.maskedSeatNames(),
            request.bookingCutoffMinutes()
        );
        ctx.json(ResponseMapper.trip(tripService.getPublic(tripId)));
    }

    // P1 DELETE is a cancel, the trip stays (as CANCELLED) for history and refunds
    public void cancel(Context ctx) {
        long tripId = APIUtils.pathId(ctx, "tripId");
        tripService.cancel(tripId);
        ctx.json(ResponseMapper.trip(tripService.getPublic(tripId)));
    }
}
