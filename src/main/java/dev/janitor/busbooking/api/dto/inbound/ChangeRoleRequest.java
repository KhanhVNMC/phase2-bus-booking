package dev.janitor.busbooking.api.dto.inbound;

import dev.janitor.busbooking.consts.UserRole;

public record ChangeRoleRequest(
	UserRole role
) {}
