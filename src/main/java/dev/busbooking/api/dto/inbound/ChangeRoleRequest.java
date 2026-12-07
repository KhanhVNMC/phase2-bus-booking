package dev.busbooking.api.dto.inbound;

import dev.busbooking.domain.consts.UserRole;

public record ChangeRoleRequest(
	UserRole role
) {}
