package dev.busbooking.support;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

import dev.busbooking.domain.consts.UserRole;
import dev.busbooking.domain.entities.User;
import dev.busbooking.domain.repos.durable.IUserRepository;

public class InMemoryUserRepository implements IUserRepository {
	private final Map<Long, User> users = new LinkedHashMap<>();
	private int createCount;
	private int updateCount;

	public User seed(User user) {
		users.put(user.id(), user);
		return user;
	}

	public int size() {
		return users.size();
	}

	public int createCount() {
		return createCount;
	}

	public int updateCount() {
		return updateCount;
	}

	@Override
	public Optional<User> get(long userId) {
		return Optional.ofNullable(users.get(userId));
	}

	@Override
	public Optional<User> getByEmail(String email) {
		for (User user : users.values()) {
			if (user.email().equals(email)) {
				return Optional.of(user);
			}
		}
		return Optional.empty();
	}

	@Override
	public boolean existsByRole(UserRole role) {
		for (User user : users.values()) {
			if (user.role() == role) {
				return true;
			}
		}
		return false;
	}

	@Override
	public User create(User user) {
		createCount++;
		users.put(user.id(), user);
		return user;
	}

	@Override
	public User update(User user) {
		updateCount++;
		if (!users.containsKey(user.id())) {
			return null;
		}
		users.put(user.id(), user);
		return user;
	}

	@Override
	public boolean markEmailVerified(long userId, long verifiedAt) {
		User existing = users.get(userId);
		if (existing == null || existing.emailVerified()) {
			return false;
		}
		User verified = new User(
			existing.id(),
			existing.fullName(),
			existing.email(),
			existing.passwordHash(),
			existing.phone(),
			existing.role(),
			existing.status(),
			true,
			existing.createdAt(),
			verifiedAt
		);
		users.put(userId, verified);
		return true;
	}
}
