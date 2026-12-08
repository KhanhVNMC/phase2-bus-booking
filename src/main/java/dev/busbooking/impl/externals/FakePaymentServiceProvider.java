package dev.busbooking.impl.externals;

import java.util.UUID;

import dev.busbooking.domain.externals.IPaymentServiceProvider;
import dev.busbooking.utils.Promise;

// aliexpress gateway
public class FakePaymentServiceProvider implements IPaymentServiceProvider {
	private final String payPagePrefix;
	
	public FakePaymentServiceProvider(String payPagePrefix) {
		this.payPagePrefix = payPagePrefix;
	}
	
	@Override
	public Promise<PaymentIntent> createPaymentIntent(long bookingId, String message, long amountVnd, long expiresAtMs) {
		String txnId = "SHAM-" + UUID.randomUUID();
		return Promise.resolved(new PaymentIntent(txnId, this.payPagePrefix + txnId));
	}
	
	// this one is not even wired up yet, fucking hell
	@Override
	public Promise<String> issueRefund(long refundLedgerId, String refundingForTxnId, long amountVnd) {
		return Promise.resolved("SHAM-REFUND-" + UUID.randomUUID());
	}
}
