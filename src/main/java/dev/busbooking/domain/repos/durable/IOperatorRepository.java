package dev.busbooking.domain.repos.durable;

import java.util.List;
import java.util.Optional;

import dev.busbooking.domain.consts.ActiveStatus;
import dev.busbooking.domain.entities.Operator;

public interface IOperatorRepository {
	Optional<Operator> get(long operatorId);
	
	// null filters are ignored
	List<Operator> search(String searchText, ActiveStatus status);
	
	Operator create(Operator operator);
	
	Operator update(Operator operator);
	
	// case insensitive, on another operator. excludedOperatorId 0 = none
	boolean existsByName(String name, long excludedOperatorId);
	
	// emails are stored lowercase
	boolean existsByEmail(String email, long excludedOperatorId);
	
	// any ACTIVE or MAINTENANCE vehicle (still ours, even if off the road): blocks going INACTIVE
	boolean ownsInServiceVehicles(long operatorId);
}
