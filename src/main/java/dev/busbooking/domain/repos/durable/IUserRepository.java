package dev.busbooking.domain.repos.durable;

import java.util.Optional;

import dev.busbooking.domain.consts.UserRole;
import dev.busbooking.domain.entities.User;

public interface IUserRepository {
	Optional<User> get(long userId);
	Optional<User> getByEmail(String email);
	boolean existsByRole(UserRole role);
	User create(User user);
	User update(User user);
	boolean markEmailVerified(long userId, long verifiedAt);
}
