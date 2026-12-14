package dev.busbooking.api.controllers;

import java.util.ArrayList;
import java.util.List;

import dev.busbooking.api.APIUtils;
import dev.busbooking.api.Access;
import dev.busbooking.api.dto.ResponseMapper;
import dev.busbooking.api.dto.inbound.CreateOperatorRequest;
import dev.busbooking.api.dto.inbound.CreateRouteRequest;
import dev.busbooking.api.dto.inbound.CreateVehicleRequest;
import dev.busbooking.api.dto.inbound.LocationRequest;
import dev.busbooking.api.dto.inbound.OperatorRequest;
import dev.busbooking.api.dto.inbound.RouteRequest;
import dev.busbooking.api.dto.inbound.VehicleRequest;
import dev.busbooking.api.dto.outbound.LocationResponse;
import dev.busbooking.api.dto.outbound.OperatorResponse;
import dev.busbooking.api.dto.outbound.RouteResponse;
import dev.busbooking.api.dto.outbound.VehicleResponse;
import dev.busbooking.domain.consts.ActiveStatus;
import dev.busbooking.domain.consts.VehicleStatus;
import dev.busbooking.domain.entities.Location;
import dev.busbooking.domain.entities.Operator;
import dev.busbooking.domain.entities.Route;
import dev.busbooking.domain.entities.Vehicle;
import dev.busbooking.domain.services.ILocationService;
import dev.busbooking.domain.services.IOperatorService;
import dev.busbooking.domain.services.IRouteService;
import dev.busbooking.domain.services.IVehicleService;
import io.javalin.http.Context;
import io.javalin.http.HttpStatus;
import io.javalin.router.JavalinDefaultRoutingApi;

// the admin catalog + the one public list (locations)
public class AdminResourceController {
    private final ILocationService locationService;
    private final IVehicleService vehicleService;
    private final IOperatorService operatorService;
    private final IRouteService routeService;
    private final ResponseMapper mapper;

    public AdminResourceController(
        ILocationService locationService, IOperatorService operatorService, IRouteService routeService,
        IVehicleService vehicleService, ResponseMapper mapper
    ) {
        this.locationService = locationService;
        this.operatorService = operatorService;
        this.routeService = routeService;
        this.vehicleService = vehicleService;
        this.mapper = mapper;
    }

    public void registerRoutes(JavalinDefaultRoutingApi router) {
        router.get("/api/locations", this::listLocations, Access.PUBLIC);
        router.get("/api/admin/locations", this::adminListLocations, Access.ADMIN);
        router.post("/api/admin/locations", this::createLocation, Access.ADMIN);
        router.put("/api/admin/locations/{locationId}", this::updateLocation, Access.ADMIN);
        router.get("/api/admin/vehicles", this::listVehicles, Access.ADMIN);
        router.post("/api/admin/vehicles", this::createVehicle, Access.ADMIN);
        router.put("/api/admin/vehicles/{vehicleId}", this::updateVehicle, Access.ADMIN);
        router.get("/api/admin/operators", this::listOperators, Access.ADMIN);
        router.post("/api/admin/operators", this::createOperator, Access.ADMIN);
        router.put("/api/admin/operators/{operatorId}", this::updateOperator, Access.ADMIN);
        router.get("/api/admin/routes", this::listRoutes, Access.ADMIN);
        router.post("/api/admin/routes", this::createRoute, Access.ADMIN);
        router.put("/api/admin/routes/{routeId}", this::updateRoute, Access.ADMIN);
    }

    // PUBLIC. The search box on the booking page
    public void listLocations(Context ctx) {
        ctx.json(locations(locationService.search(ctx.queryParam("q"))));
    }

    public void adminListLocations(Context ctx) {
        ctx.json(locations(locationService.search(ctx.queryParam("q"))));
    }

    public void createLocation(Context ctx) {
        LocationRequest request = APIUtils.body(ctx, LocationRequest.class);
        ctx.status(HttpStatus.CREATED);
        ctx.json(ResponseMapper.location(locationService.create(
            request.name(), request.province(), request.address())
        ));
    }

    public void updateLocation(Context ctx) {
        long locationId = APIUtils.pathId(ctx, "locationId");
        LocationRequest request = APIUtils.body(ctx, LocationRequest.class);
        ctx.json(ResponseMapper.location(locationService.update(
            locationId, request.name(), request.province(), request.address())
        ));
    }

    private List<LocationResponse> locations(List<Location> locations) {
        List<LocationResponse> responses = new ArrayList<>();
        for (Location location : locations) {
            responses.add(ResponseMapper.location(location));
        }
        return responses;
    }

    public void listVehicles(Context ctx) {
        Long operatorId = APIUtils.queryId(ctx, "operatorId");
        VehicleStatus status = APIUtils.queryEnum(ctx, "status", VehicleStatus.class);
        List<VehicleResponse> responses = new ArrayList<>();
        for (Vehicle vehicle : vehicleService.search(ctx.queryParam("q"), operatorId, status)) {
            responses.add(mapper.vehicle(vehicle));
        }
        ctx.json(responses);
    }

    public void createVehicle(Context ctx) {
        CreateVehicleRequest request = APIUtils.body(ctx, CreateVehicleRequest.class);
        Vehicle vehicle = vehicleService.create(
            APIUtils.parseId(request.operatorId(), "operatorId"),
            request.licensePlate(), request.vehicleType(),
            request.seatCapacity(), request.seatLabels()
        );
        ctx.status(HttpStatus.CREATED);
        ctx.json(mapper.vehicle(vehicle));
    }

    /* Cap nhat phuong tien */
    public void updateVehicle(Context ctx) {
        long vehicleId = APIUtils.pathId(ctx, "vehicleId");
        VehicleRequest request = APIUtils.body(ctx, VehicleRequest.class);
        Vehicle vehicle = vehicleService.update(
            vehicleId,
            APIUtils.parseId(request.operatorId(), "operatorId"),
            request.licensePlate(), request.vehicleType(),
            request.seatCapacity(), request.seatLabels(),
            request.status()
        );
        ctx.json(mapper.vehicle(vehicle));
    }

    // Hien thi cac nha xe voi trang thai hoat dong request yeu cau
    public void listOperators(Context ctx) {
        ActiveStatus status = APIUtils.queryEnum(ctx, "status", ActiveStatus.class);
        List<OperatorResponse> responses = new ArrayList<>();
        // Tim tat ca cac nha xe yeu cau roi tra ve
        for (Operator operator : operatorService.search(ctx.queryParam("q"), status)) {
            responses.add(ResponseMapper.operator(operator));
        }
        ctx.json(responses);
    }

    // Tao nha xe (chi admin moi dc lam)
    public void createOperator(Context ctx) {
        CreateOperatorRequest request = APIUtils.body(ctx, CreateOperatorRequest.class);
        ctx.status(HttpStatus.CREATED);
        ctx.json(ResponseMapper.operator(operatorService.create(
        	request.name(), request.address(), 
        	request.phone(), request.email()
        )));
    }

    // cap nhat thong tin nha xe, chi admin, giong pha 1
    public void updateOperator(Context ctx) {
        long operatorId = APIUtils.pathId(ctx, "operatorId");
        OperatorRequest request = APIUtils.body(ctx, OperatorRequest.class);
        ctx.json(ResponseMapper.operator(operatorService.update(
            operatorId, request.name(), request.address(), request.phone(), request.email(), request.status()
        )));
    }

    // hien thi danh sach cac chang voi active status tu reqest
    public void listRoutes(Context ctx) {
        Long originId = APIUtils.queryId(ctx, "originId");
        Long destinationId = APIUtils.queryId(ctx, "destinationId");
        ActiveStatus status = APIUtils.queryEnum(ctx, "status", ActiveStatus.class);
        List<RouteResponse> responses = new ArrayList<>();
        for (Route route : routeService.search(originId, destinationId, status)) {
            responses.add(mapper.route(route));
        }
        ctx.json(responses);
    }

    // khoi tao chang (admin only)
    public void createRoute(Context ctx) {
        CreateRouteRequest request = APIUtils.body(ctx, CreateRouteRequest.class);
        Route route = routeService.create(
            APIUtils.parseId(request.originId(), "originId"),
            APIUtils.parseId(request.destinationId(), "destinationId"),
            request.estimatedDurationMinutes()
        );
        ctx.status(HttpStatus.CREATED);
        ctx.json(mapper.route(route));
    }

    // cap nhat chang (admin only)
    public void updateRoute(Context ctx) {
        long routeId = APIUtils.pathId(ctx, "routeId");
        RouteRequest request = APIUtils.body(ctx, RouteRequest.class);
        Route route = routeService.update(
            routeId,
            APIUtils.parseId(request.originId(), "originId"),
            APIUtils.parseId(request.destinationId(), "destinationId"),
            request.estimatedDurationMinutes(),
            request.status()
        );
        ctx.json(mapper.route(route));
    }
}
