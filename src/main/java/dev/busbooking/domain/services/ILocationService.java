package dev.busbooking.domain.services;

import java.util.List;

import dev.busbooking.domain.entities.Location;

public interface ILocationService {
	Location get(long locationId);
	
	// blank searchText = all
	List<Location> search(String searchText);
	
	Location create(String name, String province, String address);
	
	Location update(long locationId, String name, String province, String address);
}
