package dev.busbooking.domain.repos.durable;

import java.util.List;
import java.util.Optional;

import dev.busbooking.domain.consts.ActiveStatus;
import dev.busbooking.domain.entities.Route;

public interface IRouteRepository {
	Optional<Route> get(long routeId);
	
	// null filters are ignored
	List<Route> search(Long originId, Long destinationId, ActiveStatus status);
	
	Route create(Route route);
	
	Route update(Route route);
	
	// another route with the same origin -> destination. excludedRouteId 0 = none
	boolean existsByEndpoints(long originId, long destinationId, long excludedRouteId);
	
	// any trip at all, past ones too: freezes origin/destination
	boolean hasAnyTrips(long routeId);
	
	// any SCHEDULED or IN_PROGRESS trip: blocks going INACTIVE
	boolean hasActiveTrips(long routeId);
}
