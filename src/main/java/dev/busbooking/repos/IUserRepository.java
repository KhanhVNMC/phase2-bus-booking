package dev.busbooking.repos;

import java.util.Optional;

import dev.busbooking.consts.UserRole;
import dev.busbooking.models.User;

public interface IUserRepository {
	Optional<User> get(long userId);
	Optional<User> getByEmail(String email);
	boolean existsByRole(UserRole role);
	User create(User user);
	User update(User user);
	boolean markEmailVerified(long userId, long verifiedAt);
}
