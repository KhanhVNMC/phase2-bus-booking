package dev.busbooking.domain.externals;

import dev.busbooking.utils.Promise;

public interface IPaymentServiceProvider {
	record PaymentIntent(
		String txnId, // PSP's transaction ref
		String paymentUrl // the url that the client use to pay
	) {}
	
	// creates a payment intent to the PSP, the message is what the thing will show for the customer
	// expiresAtMs controls when the qr code or sth ends, not our TTL (ideally its our TTL - 5m)
	Promise<PaymentIntent> createPaymentIntent(long bookingId, String message, long amountVnd, long expiresAtMs);
	
	// refundingForTxnId is the same thing in the ledger, only != null for refund requests
	// refundLedgerId is the row id itself
	Promise<String> issueRefund(long refundLedgerId, String refundingForTxnId, long amountVnd);
}