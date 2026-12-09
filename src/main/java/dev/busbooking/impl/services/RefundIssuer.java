package dev.busbooking.impl.services;

import dev.busbooking.domain.entities.PaymentLedgerEntry;
import dev.busbooking.domain.externals.IPaymentServiceProvider;
import dev.busbooking.domain.repos.durable.IPaymentLedgerRepository;

// hands the queued REFUND_OUT rows to the PSP
// born PENDING + txn_id nil (cancel, late payment) -> PSP takes it, we stamp its txnId -> its webhook finalizes it
// a PSP that blows up leaves the row nul, the next tick tries again, forever
// the PSP never pays twice
public class RefundIssuer {
	private static final int BATCH_SIZE = 100;
	
	private final IPaymentLedgerRepository ledgerRepo;
	private final IPaymentServiceProvider psp;
	
	public RefundIssuer(IPaymentLedgerRepository ledgerRepo, IPaymentServiceProvider psp) {
		this.ledgerRepo = ledgerRepo;
		this.psp = psp;
	}
	
	// one at a time, oldest first; ret how many got stamped
	public int issuePending() {
		int issued = 0;
		for (PaymentLedgerEntry refund : ledgerRepo.findUnissuedRefunds(BATCH_SIZE)) {
			String refundTxnId;
			try {
				// ledger amount is negative for OUT, the PSP wants how much to send back
				refundTxnId = this.psp.issueRefund(refund.id(), 
					refund.refundingForTxnId(), Math.abs(refund.amount())
				).await();
			} catch (Throwable e) {
				System.err.println("[refund-issuer] refund " + refund.id() + " rejected by the PSP, retrying next tick: " + e.getMessage());
				continue;
			}
			// false = another instance stamped it first, the PSP gave it the same txnId anyway
			if (ledgerRepo.populateTxnIdFor(refund.id(), refundTxnId, System.currentTimeMillis())) {
				++issued;
			}
		}
		return issued;
	}
}
