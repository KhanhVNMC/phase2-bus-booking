package dev.busbooking.domain.services;

import java.util.List;

import dev.busbooking.domain.consts.ActiveStatus;
import dev.busbooking.domain.entities.Route;

public interface IRouteService {
	Route get(long routeId);
	
	// null filters are ignored
	List<Route> search(Long originId, Long destinationId, ActiveStatus status);
	
	// starts ACTIVE
	Route create(long originId, long destinationId, Integer estimatedDurationMinutes);
	
	// origin/destination are frozen once the route has any trip; duration is always editable;
	// going INACTIVE is refused while it has SCHEDULED / IN_PROGRESS trips
	Route update(long routeId, long originId, long destinationId, Integer estimatedDurationMinutes, ActiveStatus status);
}
