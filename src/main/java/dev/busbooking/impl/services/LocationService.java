package dev.busbooking.impl.services;

import dev.busbooking.domain.Venera;
import dev.busbooking.domain.consts.ServiceFailure;
import java.util.List;

import dev.busbooking.domain.entities.Location;
import dev.busbooking.domain.repos.durable.ILocationRepository;
import dev.busbooking.domain.services.ILocationService;
import dev.busbooking.domain.services.ServiceException;
import dev.busbooking.utils.Snowflake;
import dev.busbooking.utils.Sputnik;

// locations are freely editable at any time, only the name + province + address must stay unique
public class LocationService implements ILocationService {
	private final ILocationRepository locationRepo;
	
	public LocationService(ILocationRepository locationRepo) {
		this.locationRepo = locationRepo;
	}
	
	@Override
	public Location get(long locationId) {
		var location = locationRepo.get(locationId);
		if (location.isEmpty()) {
			throw ServiceException.notFound("Location not found");
		}
		return location.get();
	}
	
	@Override
	public List<Location> search(String searchText) {
		return locationRepo.search(Sputnik.trimToNull(searchText));
	}
	
	@Override
	public Location create(String name, String province, String address) {
		Location location = new Location(
			Snowflake.get().nextId(),
			Venera.requireText(name, "name", 100),
			Venera.requireText(province, "province", 100),
			Venera.requireText(address, "address", 255)
		);
		this.requireUnique(location);
		return locationRepo.create(location);
	}
	
	@Override
	public Location update(long locationId, String name, String province, String address) {
		this.get(locationId);
		Location location = new Location(
			locationId,
			Venera.requireText(name, "name", 100),
			Venera.requireText(province, "province", 100),
			Venera.requireText(address, "address", 255)
		);
		this.requireUnique(location);
		return locationRepo.update(location);
	}
	
	private void requireUnique(Location location) {
		if (locationRepo.existsByIdentity(location.name(), location.province(), location.address(), location.id())) {
			throw ServiceException.failed(ServiceFailure.LOCATION_ALREADY_EXISTS, "A location with the same name, province and address already exists");
		}
	}
}
