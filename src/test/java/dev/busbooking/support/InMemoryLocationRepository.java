package dev.busbooking.support;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import dev.busbooking.domain.entities.Location;
import dev.busbooking.domain.repos.durable.ILocationRepository;
import dev.busbooking.utils.Sputnik;

public class InMemoryLocationRepository implements ILocationRepository {
	private final Map<Long, Location> locations = new LinkedHashMap<>();
	private int createCount;
	private int updateCount;
	private String lastSearchText;

	public Location seed(Location location) {
		locations.put(location.id(), location);
		return location;
	}

	public int size() {
		return locations.size();
	}

	public int createCount() {
		return createCount;
	}

	public int updateCount() {
		return updateCount;
	}

	public String lastSearchText() {
		return lastSearchText;
	}

	@Override
	public Optional<Location> get(long locationId) {
		return Optional.ofNullable(locations.get(locationId));
	}

	@Override
	public List<Location> search(String searchText) {
		lastSearchText = searchText;
		if (searchText == null) {
			return new ArrayList<>(locations.values());
		}
		String needle = Sputnik.toLower(Sputnik.unaccent(searchText));
		List<Location> results = new ArrayList<>();
		for (Location location : locations.values()) {
			if (contains(location.name(), needle)
				|| contains(location.province(), needle)
				|| contains(location.address(), needle)) {
				results.add(location);
			}
		}
		return results;
	}

	@Override
	public Location create(Location location) {
		createCount++;
		locations.put(location.id(), location);
		return location;
	}

	@Override
	public Location update(Location location) {
		updateCount++;
		if (!locations.containsKey(location.id())) {
			return null;
		}
		locations.put(location.id(), location);
		return location;
	}

	@Override
	public boolean existsByIdentity(String name, String province, String address, long excludedLocationId) {
		for (Location location : locations.values()) {
			if (location.id() != excludedLocationId
				&& location.name().equalsIgnoreCase(name)
				&& location.province().equalsIgnoreCase(province)
				&& location.address().equalsIgnoreCase(address)) {
				return true;
			}
		}
		return false;
	}

	private static boolean contains(String haystack, String needle) {
		return Sputnik.toLower(Sputnik.unaccent(haystack)).contains(needle);
	}
}
