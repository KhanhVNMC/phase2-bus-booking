package dev.busbooking.api.dto.inbound;

import dev.busbooking.consts.UserRole;

public record ChangeRoleRequest(
	UserRole role
) {}
