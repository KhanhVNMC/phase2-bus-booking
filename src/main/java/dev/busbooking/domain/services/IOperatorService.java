package dev.busbooking.domain.services;

import java.util.List;

import dev.busbooking.domain.consts.ActiveStatus;
import dev.busbooking.domain.entities.Operator;

public interface IOperatorService {
	Operator get(long operatorId);
	
	// null filters are ignored
	List<Operator> search(String searchText, ActiveStatus status);
	
	// starts ACTIVE
	Operator create(String name, String address, String phone, String email);
	
	// going INACTIVE is refused while it still owns ACTIVE / MAINTENANCE vehicles
	Operator update(long operatorId, String name, String address, String phone, String email, ActiveStatus status);
}
