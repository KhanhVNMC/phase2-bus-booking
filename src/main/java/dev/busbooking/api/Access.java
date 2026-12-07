package dev.busbooking.api;

import dev.busbooking.domain.consts.UserRole;
import io.javalin.security.RouteRole;

// every route MUST declare one, the middleware refuses routes that forgot
public enum Access implements RouteRole {
	PUBLIC, LOGGED_IN, USER, ADMIN, SUPER_ADMIN;
	
	public boolean permits(UserRole role) {
		switch (this) {
			case PUBLIC:
			case LOGGED_IN: return true;
			case USER: return role == UserRole.USER;
			case ADMIN: return role == UserRole.ADMIN || role == UserRole.SUPER_ADMIN;
			case SUPER_ADMIN: return role == UserRole.SUPER_ADMIN;
			default: return false;
		}
	}
}
