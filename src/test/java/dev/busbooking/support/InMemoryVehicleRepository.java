package dev.busbooking.support;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import dev.busbooking.domain.consts.VehicleStatus;
import dev.busbooking.domain.entities.Vehicle;
import dev.busbooking.domain.repos.durable.IVehicleRepository;
import dev.busbooking.utils.Sputnik;

public class InMemoryVehicleRepository implements IVehicleRepository {
	private final Map<Long, Vehicle> vehicles = new LinkedHashMap<>();
	private final Set<Long> onDutyVehicles = new HashSet<>();
	private int createCount;
	private int updateCount;
	private String lastSearchText;
	private Long lastSearchOperatorId;
	private VehicleStatus lastSearchStatus;

	public Vehicle seed(Vehicle vehicle) {
		vehicles.put(vehicle.id(), vehicle);
		return vehicle;
	}

	public void setOnDuty(long vehicleId, boolean onDuty) {
		if (onDuty) {
			onDutyVehicles.add(vehicleId);
		} else {
			onDutyVehicles.remove(vehicleId);
		}
	}

	public int size() {
		return vehicles.size();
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

	public Long lastSearchOperatorId() {
		return lastSearchOperatorId;
	}

	public VehicleStatus lastSearchStatus() {
		return lastSearchStatus;
	}

	@Override
	public Optional<Vehicle> get(long vehicleId) {
		return Optional.ofNullable(vehicles.get(vehicleId));
	}

	@Override
	public List<Vehicle> search(String searchText, Long operatorId, VehicleStatus status) {
		lastSearchText = searchText;
		lastSearchOperatorId = operatorId;
		lastSearchStatus = status;
		String needle = searchText == null ? null : Sputnik.toLower(Sputnik.unaccent(searchText));
		List<Vehicle> results = new ArrayList<>();
		for (Vehicle vehicle : vehicles.values()) {
			if (operatorId != null && vehicle.operatorId() != operatorId) {
				continue;
			}
			if (status != null && vehicle.status() != status) {
				continue;
			}
			if (needle != null
				&& !Sputnik.toLower(vehicle.licensePlate()).contains(needle)
				&& !Sputnik.toLower(Sputnik.unaccent(vehicle.vehicleType())).contains(needle)) {
				continue;
			}
			results.add(vehicle);
		}
		return results;
	}

	@Override
	public boolean existsByPlate(String licensePlate) {
		for (Vehicle vehicle : vehicles.values()) {
			if (vehicle.licensePlate().equals(licensePlate)) {
				return true;
			}
		}
		return false;
	}

	@Override
	public Vehicle create(Vehicle vehicle) {
		createCount++;
		vehicles.put(vehicle.id(), vehicle);
		return vehicle;
	}

	@Override
	public Vehicle update(Vehicle vehicle) {
		updateCount++;
		if (!vehicles.containsKey(vehicle.id())) {
			return null;
		}
		vehicles.put(vehicle.id(), vehicle);
		return vehicle;
	}

	@Override
	public boolean isOnDuty(long vehicleId) {
		return onDutyVehicles.contains(vehicleId);
	}
}
