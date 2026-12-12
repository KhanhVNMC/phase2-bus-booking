package dev.busbooking.impl.services;

import dev.busbooking.domain.consts.ServiceFailure;
import java.util.List;

import dev.busbooking.domain.Venera;
import dev.busbooking.domain.consts.ActiveStatus;
import dev.busbooking.domain.entities.Operator;
import dev.busbooking.domain.repos.durable.IOperatorRepository;
import dev.busbooking.domain.services.IOperatorService;
import dev.busbooking.domain.services.ServiceException;
import dev.busbooking.utils.Snowflake;
import dev.busbooking.utils.Sputnik;

// an operator (nha xe) is freely editable; INACTIVE = retired, no new trips, hidden from the public
public class OperatorService implements IOperatorService {
	private final IOperatorRepository operatorRepo;
	
	public OperatorService(IOperatorRepository operatorRepo) {
		this.operatorRepo = operatorRepo;
	}
	
	@Override
	public Operator get(long operatorId) {
		var operator = operatorRepo.get(operatorId);
		if (operator.isEmpty()) {
			throw ServiceException.notFound("Operator not found");
		}
		return operator.get();
	}
	
	@Override
	public List<Operator> search(String searchText, ActiveStatus status) {
		return operatorRepo.search(Sputnik.trimToNull(searchText), status);
	}
	
	@Override
	public Operator create(String name, String address, String phone, String email) {
		Operator operator = new Operator(
			Snowflake.get().nextId(),
			Venera.requireText(name, "name", 150),
			Venera.requireText(address, "address", 255),
			Venera.requirePhone(phone, "phone"),
			Venera.requireEmail(email, "email"),
			ActiveStatus.ACTIVE,
			System.currentTimeMillis()
		);
		this.requireUnique(operator);
		return operatorRepo.create(operator);
	}
	
	@Override
	public Operator update(long operatorId, String name, String address, String phone, String email, ActiveStatus status) {
		Operator current = this.get(operatorId);
		if (status == null) {
			throw ServiceException.invalid("status is required");
		}
		Operator operator = new Operator(
			operatorId,
			Venera.requireText(name, "name", 150),
			Venera.requireText(address, "address", 255),
			Venera.requirePhone(phone, "phone"),
			Venera.requireEmail(email, "email"),
			status,
			current.createdAt()
		);
		this.requireUnique(operator);
		boolean retiring = current.status() == ActiveStatus.ACTIVE && status == ActiveStatus.INACTIVE;
		// basically if you flip ACTIVE -> INACTIVE operators (nha xe) that still owns active vehicle
		// -> refuse, because an inactive operator cannot operate in service vehicles ffs
		if (retiring && operatorRepo.ownsInServiceVehicles(operatorId)) {
			throw ServiceException.failed(ServiceFailure.OPERATOR_IN_USE, "Operator still owns ACTIVE or MAINTENANCE vehicles");
		}
		return operatorRepo.update(operator);
	}
	
	private void requireUnique(Operator operator) {
		if (operatorRepo.existsByName(operator.name(), operator.id())) {
			throw ServiceException.failed(ServiceFailure.OPERATOR_ALREADY_EXISTS, "An operator with this name already exists");
		}
		if (operatorRepo.existsByEmail(operator.email(), operator.id())) {
			throw ServiceException.failed(ServiceFailure.OPERATOR_ALREADY_EXISTS, "An operator with this email already exists");
		}
	}
}
