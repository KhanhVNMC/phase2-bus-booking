package dev.busbooking.support;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import dev.busbooking.domain.externals.IPaymentServiceProvider;
import dev.busbooking.utils.Promise;

public class StubPaymentServiceProvider implements IPaymentServiceProvider {
	public record IntentCall(long bookingId, String message, long amountVnd, long expiresAtMs) {}
	public record RefundCall(long refundLedgerId, String refundingForTxnId, long amountVnd) {}

	private final List<IntentCall> intentCalls = new ArrayList<>();
	private final List<RefundCall> refundCalls = new ArrayList<>();
	private final Map<Long, Exception> refundRejections = new HashMap<>();
	private final Map<Long, RuntimeException> refundThrows = new HashMap<>();
	private Exception intentRejection;
	private RuntimeException intentThrow;

	public void rejectIntentsWith(Exception error) {
		this.intentRejection = error;
	}

	public void throwOnIntent(RuntimeException error) {
		this.intentThrow = error;
	}

	public void rejectRefundFor(long refundLedgerId, Exception error) {
		refundRejections.put(refundLedgerId, error);
	}

	public void throwOnRefundFor(long refundLedgerId, RuntimeException error) {
		refundThrows.put(refundLedgerId, error);
	}

	public List<IntentCall> intentCalls() {
		return List.copyOf(intentCalls);
	}

	public List<RefundCall> refundCalls() {
		return List.copyOf(refundCalls);
	}

	@Override
	public Promise<PaymentIntent> createPaymentIntent(long bookingId, String message, long amountVnd, long expiresAtMs) {
		intentCalls.add(new IntentCall(bookingId, message, amountVnd, expiresAtMs));
		if (intentThrow != null) {
			throw intentThrow;
		}
		if (intentRejection != null) {
			return Promise.rejected(intentRejection);
		}
		String txnId = "TXN-" + intentCalls.size();
		return Promise.resolved(new PaymentIntent(txnId, "/pay/gateway/" + txnId));
	}

	@Override
	public Promise<String> issueRefund(long refundLedgerId, String refundingForTxnId, long amountVnd) {
		refundCalls.add(new RefundCall(refundLedgerId, refundingForTxnId, amountVnd));
		if (refundThrows.containsKey(refundLedgerId)) {
			throw refundThrows.get(refundLedgerId);
		}
		if (refundRejections.containsKey(refundLedgerId)) {
			return Promise.rejected(refundRejections.get(refundLedgerId));
		}
		return Promise.resolved("REFUND-TXN-" + refundLedgerId);
	}
}
