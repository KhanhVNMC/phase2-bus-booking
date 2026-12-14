package dev.busbooking.api.controllers;

import dev.busbooking.api.APIUtils;
import dev.busbooking.api.Access;
import dev.busbooking.api.dto.ResponseMapper;
import dev.busbooking.api.dto.inbound.ChangeRoleRequest;
import dev.busbooking.api.dto.inbound.LoginRequest;
import dev.busbooking.api.dto.inbound.RegisterRequest;
import dev.busbooking.api.dto.inbound.ResendVerificationRequest;
import dev.busbooking.api.dto.inbound.UpdateProfileRequest;
import dev.busbooking.api.dto.inbound.VerifyEmailRequest;
import dev.busbooking.api.dto.outbound.LoginResponse;
import dev.busbooking.api.dto.outbound.MessageResponse;
import dev.busbooking.domain.services.IAuthService;
import dev.busbooking.domain.services.IUserService;
import dev.busbooking.domain.services.IAuthService.LoginResult;
import dev.busbooking.domain.services.IAuthService.Principal;
import io.javalin.http.Context;
import io.javalin.http.HttpStatus;
import io.javalin.router.JavalinDefaultRoutingApi;

// cho /api/auth/* and /api/users/me, voi pha 1 paths va status codes
public class AuthController {
    private final IAuthService authService;
    private final IUserService userService;

    public AuthController(IAuthService authService, IUserService userService) {
        this.authService = authService;
        this.userService = userService;
    }

    public void registerRoutes(JavalinDefaultRoutingApi router) {
        router.post("/api/auth/register", this::register, Access.PUBLIC);
        router.post("/api/auth/login", this::login, Access.PUBLIC);
        router.get("/api/auth/me", this::me, Access.LOGGED_IN);
        router.get("/api/users/me", this::me, Access.LOGGED_IN);
        router.put("/api/users/me", this::updateMe, Access.LOGGED_IN);
        router.put("/api/admin/users/{userId}/role", this::changeRole, Access.SUPER_ADMIN);
        // Email
        router.post("/api/auth/resend-verification", this::resendVerification, Access.PUBLIC);
        router.post("/api/auth/verify-email", this::verifyEmail, Access.PUBLIC);
    }

    public void register(Context ctx) {
        RegisterRequest request = APIUtils.body(ctx, RegisterRequest.class);
        var user = authService.register(request.fullName(), request.email(), request.password(), request.phone());
        ctx.status(HttpStatus.CREATED);
        ctx.header("Cache-Control", "no-store");
        ctx.json(ResponseMapper.user(user));
    }

    public void login(Context ctx) {
        LoginRequest request = APIUtils.body(ctx, LoginRequest.class);
        LoginResult result = authService.login(request.email(), request.password());
        ctx.header("Cache-Control", "no-store");
        ctx.json(new LoginResponse(result.token(), "Bearer", result.expiresInSeconds(), ResponseMapper.user(result.user())));
    }

    public void me(Context ctx) {
        Principal principal = APIUtils.principal(ctx);
        ctx.json(ResponseMapper.user(userService.getProfile(principal.userId())));
    }

    public void updateMe(Context ctx) {
        Principal principal = APIUtils.principal(ctx);
        UpdateProfileRequest request = APIUtils.body(ctx, UpdateProfileRequest.class);
        ctx.json(ResponseMapper.user(userService.updateProfile(
            principal.userId(), request.fullName(), request.phone()
        )));
    }

    /* cai token chi de dua qua buoc dau, buoc sau van check db binh thuong */
    public void changeRole(Context ctx) {
        Principal principal = APIUtils.principal(ctx);
        long targetUserId = APIUtils.pathId(ctx, "userId");
        ChangeRoleRequest request = APIUtils.body(ctx, ChangeRoleRequest.class);
        ctx.json(ResponseMapper.user(userService.changeRole(principal.userId(), targetUserId, request.role())));
    }

    public void resendVerification(Context ctx) {
        ResendVerificationRequest request = APIUtils.body(ctx, ResendVerificationRequest.class);
        authService.resendVerification(request.email());
        ctx.status(HttpStatus.ACCEPTED);
        ctx.json(new MessageResponse("Resent verification email."));
    }

    public void verifyEmail(Context ctx) {
        VerifyEmailRequest request = APIUtils.body(ctx, VerifyEmailRequest.class);
        authService.verifyEmail(request.email(), request.code());
        ctx.status(HttpStatus.NO_CONTENT);
    }
}
