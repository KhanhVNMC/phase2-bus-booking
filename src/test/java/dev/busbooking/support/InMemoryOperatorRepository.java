package dev.busbooking.support;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import dev.busbooking.domain.consts.ActiveStatus;
import dev.busbooking.domain.entities.Operator;
import dev.busbooking.domain.repos.durable.IOperatorRepository;
import dev.busbooking.utils.Sputnik;

public class InMemoryOperatorRepository implements IOperatorRepository {
	private final Map<Long, Operator> operators = new LinkedHashMap<>();
	private final Set<Long> inServiceVehicleOwners = new HashSet<>();
	private int createCount;
	private int updateCount;
	private String lastSearchText;
	private ActiveStatus lastSearchStatus;

	public Operator seed(Operator operator) {
		operators.put(operator.id(), operator);
		return operator;
	}

	public void setOwnsInServiceVehicles(long operatorId, boolean owns) {
		if (owns) {
			inServiceVehicleOwners.add(operatorId);
		} else {
			inServiceVehicleOwners.remove(operatorId);
		}
	}

	public int size() {
		return operators.size();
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

	public ActiveStatus lastSearchStatus() {
		return lastSearchStatus;
	}

	@Override
	public Optional<Operator> get(long operatorId) {
		return Optional.ofNullable(operators.get(operatorId));
	}

	@Override
	public List<Operator> search(String searchText, ActiveStatus status) {
		lastSearchText = searchText;
		lastSearchStatus = status;
		String needle = searchText == null ? null : Sputnik.toLower(Sputnik.unaccent(searchText));
		List<Operator> results = new ArrayList<>();
		for (Operator operator : operators.values()) {
			if (status != null && operator.status() != status) {
				continue;
			}
			if (needle != null && !Sputnik.toLower(Sputnik.unaccent(operator.name())).contains(needle)) {
				continue;
			}
			results.add(operator);
		}
		return results;
	}

	@Override
	public Operator create(Operator operator) {
		createCount++;
		operators.put(operator.id(), operator);
		return operator;
	}

	@Override
	public Operator update(Operator operator) {
		updateCount++;
		if (!operators.containsKey(operator.id())) {
			return null;
		}
		operators.put(operator.id(), operator);
		return operator;
	}

	@Override
	public boolean existsByName(String name, long excludedOperatorId) {
		for (Operator operator : operators.values()) {
			if (operator.id() != excludedOperatorId && operator.name().equalsIgnoreCase(name)) {
				return true;
			}
		}
		return false;
	}

	@Override
	public boolean existsByEmail(String email, long excludedOperatorId) {
		for (Operator operator : operators.values()) {
			if (operator.id() != excludedOperatorId && operator.email().equals(email)) {
				return true;
			}
		}
		return false;
	}

	@Override
	public boolean ownsInServiceVehicles(long operatorId) {
		return inServiceVehicleOwners.contains(operatorId);
	}
}
