package dev.busbooking.domain.consts;

// what went wrong, the name goes to the client as the "error" code and the api edge maps it to a status code
public enum ServiceFailure {
	ROUTE_IN_USE, // 409
	ROUTE_ALREADY_EXISTS, // 409
	ROUTE_ENDPOINTS_LOCKED, // 409
	OPERATOR_IN_USE, // 409
	OPERATOR_ALREADY_EXISTS, // 409
	OPERATOR_INACTIVE, // 409
	VEHICLE_IN_USE, // 409
	VEHICLE_ALREADY_EXISTS, // 409
	VEHICLE_IDENTITY_LOCKED, // 409
	LOCATION_ALREADY_EXISTS, // 409
	EMAIL_ALREADY_EXISTS, // 409
	ACCOUNT_NOT_ELIGIBLE, // 409
	TRIP_CONFLICT, // 409
	TRIP_SALES_CLOSED, // 409 (cutoff)
	INSUFFICIENT_SEATS, // 409
	BUSINESS_ERROR, // 400
	INVALID_VERIFICATION_CODE, // 400
	INVALID_REQUEST, // 400: the body itself is broken
	
	// == GENERIC ERROR CODE ==
	VALIDATION_ERROR, // 400
	UNAUTHORIZED, // 401
	FORBIDDEN, // 403
	NOT_FOUND, // 404
	CONFLICT, // 409: the rules or the current state say no
	GONE, // 410: the endpoint was retired on this server
	RATE_LIMITED, // 429
	UNAVAILABLE // 503: a dependency (cache rebuild, payment, ...) did not answer in time
}
