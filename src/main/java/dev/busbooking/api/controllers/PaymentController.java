package dev.busbooking.api.controllers;

import dev.busbooking.api.APIUtils;
import dev.busbooking.api.Access;
import dev.busbooking.api.dto.inbound.PaymentCallbackRequest;
import dev.busbooking.domain.consts.ServiceFailure;
import dev.busbooking.domain.security.IWebhookSignatures;
import dev.busbooking.domain.services.IBookingService;
import dev.busbooking.domain.services.ServiceException;
import io.javalin.http.Context;
import io.javalin.http.HttpStatus;
import io.javalin.router.JavalinDefaultRoutingApi;

// the PSP side of the api, nothing here is called by human users
public class PaymentController {
	public static final String SIGNATURE_HEADER = "X-Gateway-Signature";
	
	private final IBookingService bookingService;
	private final IWebhookSignatures signatures;
	
	public PaymentController(IBookingService bookingService, IWebhookSignatures signatures) {
		this.bookingService = bookingService;
		this.signatures = signatures;
	}
	
	public void registerRoutes(JavalinDefaultRoutingApi router) {
		// PUBLIC to the jwt middleware, the gateway has no account, duh; the signature is its credential
		router.post("/api/payments/callback", this::callback, Access.PUBLIC);
	}
	
	// the gateway retries until it sees a 2xx, settlePayment is safe to call twice
	public void callback(Context ctx) {
		// verify the exact bytes received, before parsing anything out of them
		if (!this.signatures.verify(ctx.bodyAsBytes(), ctx.header(SIGNATURE_HEADER))) {
			throw ServiceException.failed(ServiceFailure.UNAUTHORIZED, "Invalid gateway signature");
		}
		// be EXTREMELY strict here, since this is PAYMENT, money, you know
		// COLD HARD CASH (well, its digital so its warm but you get my point)
		PaymentCallbackRequest request = APIUtils.body(ctx, PaymentCallbackRequest.class);
		if (request.txnId() == null || request.txnId().isBlank()) {
			throw ServiceException.invalid("txnId is required");
		}
		if (request.outcome() == null) {
			throw ServiceException.invalid("outcome is required");
		}
		this.bookingService.settlePayment(request.txnId().trim(), request.outcome());
		ctx.status(HttpStatus.NO_CONTENT);
	}
}
