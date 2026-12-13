package dev.busbooking.support;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import dev.busbooking.domain.consts.ActiveStatus;
import dev.busbooking.domain.entities.Route;
import dev.busbooking.domain.repos.durable.IRouteRepository;

public class InMemoryRouteRepository implements IRouteRepository {
	private final Map<Long, Route> routes = new LinkedHashMap<>();
	private final Set<Long> routesWithAnyTrips = new HashSet<>();
	private final Set<Long> routesWithActiveTrips = new HashSet<>();
	private int createCount;
	private int updateCount;

	public Route seed(Route route) {
		routes.put(route.id(), route);
		return route;
	}

	public void setHasAnyTrips(long routeId, boolean hasAny) {
		if (hasAny) {
			routesWithAnyTrips.add(routeId);
		} else {
			routesWithAnyTrips.remove(routeId);
		}
	}

	public void setHasActiveTrips(long routeId, boolean hasActive) {
		if (hasActive) {
			routesWithActiveTrips.add(routeId);
		} else {
			routesWithActiveTrips.remove(routeId);
		}
	}

	public int size() {
		return routes.size();
	}

	public int createCount() {
		return createCount;
	}

	public int updateCount() {
		return updateCount;
	}

	@Override
	public Optional<Route> get(long routeId) {
		return Optional.ofNullable(routes.get(routeId));
	}

	@Override
	public List<Route> search(Long originId, Long destinationId, ActiveStatus status) {
		List<Route> results = new ArrayList<>();
		for (Route route : routes.values()) {
			if (originId != null && route.originId() != originId) {
				continue;
			}
			if (destinationId != null && route.destinationId() != destinationId) {
				continue;
			}
			if (status != null && route.status() != status) {
				continue;
			}
			results.add(route);
		}
		return results;
	}

	@Override
	public Route create(Route route) {
		createCount++;
		routes.put(route.id(), route);
		return route;
	}

	@Override
	public Route update(Route route) {
		updateCount++;
		if (!routes.containsKey(route.id())) {
			return null;
		}
		routes.put(route.id(), route);
		return route;
	}

	@Override
	public boolean existsByEndpoints(long originId, long destinationId, long excludedRouteId) {
		for (Route route : routes.values()) {
			if (route.id() != excludedRouteId
				&& route.originId() == originId
				&& route.destinationId() == destinationId) {
				return true;
			}
		}
		return false;
	}

	@Override
	public boolean hasAnyTrips(long routeId) {
		return routesWithAnyTrips.contains(routeId);
	}

	@Override
	public boolean hasActiveTrips(long routeId) {
		return routesWithActiveTrips.contains(routeId);
	}
}
