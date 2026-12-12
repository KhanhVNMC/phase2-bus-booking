package dev.busbooking.domain.repos.durable;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

import dev.busbooking.domain.consts.LedgerStatus;
import dev.busbooking.domain.entities.Booking;
import dev.busbooking.domain.entities.PaymentLedgerEntry;

public interface IPaymentLedgerRepository {
	// uh
	Optional<PaymentLedgerEntry> findByTxnId(Object existingTx, String txnId);
	
	// insert a new ledger entry, return false if unique constraint violated
	// the ledger is created at the start of a txn with the PSP. 
	// it spawns with txnId != nil for PAYMENT_IN and unpopulated for REFUND_OUT 
	// (all status = PENDING)
	// the refundingForTxnId on the other hand, is != ONLY on REFUND_OUT
	boolean create(Object txContext, PaymentLedgerEntry entry);
	
	default boolean create(PaymentLedgerEntry entry) {
		return this.create(null, entry);
	}
	
	// stamp the txn id into an ledger entry txn_id column
	// column needs to be null to get stamped, ret true if populated successfully
	boolean populateTxnIdFor(long ledgerId, String txnIdFromPsp, long updatedAt);
	
	// REFUND_OUT rows not handed to the PSP yet, rows that are:
	// status = PENDING, txn_id = nil, ret by oldest -> newest
	List<PaymentLedgerEntry> findUnissuedRefunds(int limit);
	
	// finalize a transaction by flipping it from PENDING to either SUCCEEDED or
	// FAILED, ret true if row update is successful
	boolean finalizeTransaction(Object txContext, String txnId, LedgerStatus newStatus, long updatedAt);
	
	// tomatoes (the txContext here is a way for me to smuggle EntityManager around btw)
	void queueRefundsWithTransact(Object txContext, long now, Collection<Booking> cancelledBookings);
	
	// tomato
	default void queueRefundWithTransact(Object txContext, long now, Booking cancelledBooking) {
		this.queueRefundsWithTransact(txContext, now, List.of(cancelledBooking)); // not that memory efficient
	}
}