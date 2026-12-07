package dev.busbooking.api;

import dev.busbooking.domain.services.IAuthService;
import dev.busbooking.domain.services.IAuthService.Principal;
import dev.busbooking.domain.consts.ServiceFailure;
import dev.busbooking.domain.services.ServiceException;
import io.javalin.http.Context;
import io.javalin.http.Handler;
import io.javalin.security.RouteRole;

public final class AuthenticationMiddleware {
    private static final String BEARER = "Bearer ";

    private final IAuthService authService;

    public AuthenticationMiddleware(IAuthService authService) {
        this.authService = authService;
    }
    
	public Handler handler() {
		return this::authenticate;
	}
	
	private void authenticate(Context ctx) {
		var roles = ctx.routeRoles();
		if (roles.isEmpty()) {
			// forgot to declare it, dont let it slip 
			throw new IllegalStateException("Route has no Access declared: " + ctx.path());
		}
		if (roles.contains(Access.PUBLIC)) {
			return; // public, a token here is ignored
		}
		String header = ctx.header("Authorization");
		if (header == null || header.isBlank()) {
			throw ServiceException.failed(ServiceFailure.UNAUTHORIZED, "Authentication required");
		}
		String token = header;
		if (header.regionMatches(true, 0, BEARER, 0, BEARER.length())) {
			token = header.substring(BEARER.length());
		}
		Principal principal = this.authService.authenticate(token);
		for (RouteRole role : roles) {
			if (((Access) role).permits(principal.role())) {
				ctx.attribute(APIUtils.PRINCIPAL, principal);
				return;
			}
		}
		throw ServiceException.failed(ServiceFailure.FORBIDDEN, "You do not have permission to perform this operation");
	}
}
