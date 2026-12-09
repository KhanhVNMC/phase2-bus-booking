package dev.busbooking.domain.entities;

import dev.busbooking.domain.consts.LedgerEntryType;
import dev.busbooking.domain.consts.LedgerStatus;

// append-only ledger tracking inbound and refunds (outbound) per booking
public record PaymentLedgerEntry(
	long id,
	long bookingId,
	LedgerEntryType entryType,
	long amount, // VND, positive for IN, negative for OUT (my bank's pov)
	LedgerStatus status,
	String txnId, // psp transaction (TXN) reference
	String refundingForTxnId, // for refunds entries ONLY: point to another IN's txnId
	long createdAt,
	long updatedAt
) {
	public static PaymentLedgerEntry payIn(long id, long bookingId, long amount, String txnId, long now) {
		return new PaymentLedgerEntry(id, bookingId, LedgerEntryType.PAYMENT_IN, Math.abs(amount), LedgerStatus.PENDING, 
			txnId, null, 
			now, now
		);
	}
	
	public static PaymentLedgerEntry refund(long id, long bookingId, long amount, String refundingForTxnId, long now) {
		return new PaymentLedgerEntry(id, bookingId, LedgerEntryType.REFUND_OUT, -Math.abs(amount), LedgerStatus.PENDING, 
			null, refundingForTxnId, 
			now, now
		);
	}
}