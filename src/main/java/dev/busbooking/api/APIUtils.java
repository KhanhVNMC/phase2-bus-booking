package dev.busbooking.api;

import dev.busbooking.domain.consts.ServiceFailure;
import dev.busbooking.domain.services.ServiceException;
import dev.busbooking.domain.services.IAuthService.Principal;
import dev.busbooking.utils.QWordPtr;
import dev.busbooking.utils.Sputnik;
import io.javalin.http.Context;

public class APIUtils {
    public static final String PRINCIPAL = "principal";

    public static long parseId(String value, String fieldName) {
        if (value == null || value.isBlank()) {
            throw ServiceException.invalid(fieldName + " is required");
        }
        long parsed;
        try {
            parsed = Long.parseLong(value.trim());
        } catch (NumberFormatException e) {
            throw ServiceException.invalid(fieldName + " is not a valid id");
        }
        if (parsed <= 0) {
            throw ServiceException.invalid(fieldName + " is not a valid id");
        }
        return parsed;
    }

    public static long pathId(Context ctx, String name) {
        return parseId(ctx.pathParam(name), name);
    }

    // Set by the middleware on every non-PUBLIC route
    public static Principal principal(Context ctx) {
        Principal principal = ctx.attribute(PRINCIPAL);
        if (principal == null) {
            throw ServiceException.failed(ServiceFailure.UNAUTHORIZED, "Authentication required");
        }
        return principal;
    }

    // A body that is not json, or has a field of the wrong type, is an client error
    public static <T> T body(Context ctx, Class<T> bodyClass) {
        T parsed;
		try {
			parsed = ctx.bodyAsClass(bodyClass);
		} catch (Exception e) {
			throw ServiceException.failed(ServiceFailure.INVALID_REQUEST, "Malformed request body");
		}
		if (parsed == null) {
			throw ServiceException.failed(ServiceFailure.INVALID_REQUEST, "Request body is required");
		}
        return parsed;
    }

	public static Long parseOptionalId(String value, String fieldName) {
		if (value == null || value.isBlank()) {
			return null;
		}
		return parseId(value, fieldName);
	}
	
	public static Long queryId(Context ctx, String name) {
		return parseOptionalId(ctx.queryParam(name), name);
	}
	
	public static <E extends Enum<E>> E queryEnum(Context ctx, String name, Class<E> enumClass) {
		String value = ctx.queryParam(name);
		if (value == null || value.isBlank()) {
			return null;
		}
		try {
			return Enum.valueOf(enumClass, value.trim());
		} catch (IllegalArgumentException e) {
			throw ServiceException.invalid(name + " is not a valid " + enumClass.getSimpleName());
		}
	}
	
	// 0-based index, 0 is the first page
	public static Long queryPageIndex(Context ctx) {
		try {
			return Sputnik.parsePageIndex(ctx.queryParam("page"));
		} catch (IllegalArgumentException e) {
			throw ServiceException.invalid("page is not a valid page index");
		}
	}
	
	public static Long queryPageSize(Context ctx) {
		try {
			return Sputnik.parsePageSize(ctx.queryParam("size"));
		} catch (IllegalArgumentException e) {
			throw ServiceException.invalid("size is not a valid page size");
		}
	}
	
	public static void headerTotalItems(Context ctx, QWordPtr ptr) {
		if (ptr.i64 > 0) ctx.header("X-Total-Items", String.valueOf(ptr.i64));
	}
}

