package dev.busbooking.repos;

import java.util.List;
import java.util.Optional;

import dev.busbooking.consts.VehicleStatus;
import dev.busbooking.models.Vehicle;

public interface IVehicleRepository {
	Optional<Vehicle> get(long vehicleId);
	
	// null filters are ignored
	List<Vehicle> search(String searchText, Long operatorId, VehicleStatus status);
	
	boolean existsByPlate(String licensePlate);
	
	Vehicle create(Vehicle vehicle);
	
	// only operator and status are written, everything else is immutable
	Vehicle update(Vehicle vehicle);
	
	// any SCHEDULED or IN_PROGRESS trip on it: blocks an operator change and leaving ACTIVE
	boolean isOnDuty(long vehicleId);
}
