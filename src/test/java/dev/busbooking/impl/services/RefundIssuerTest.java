package dev.busbooking.impl.services;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import dev.busbooking.domain.consts.LedgerEntryType;
import dev.busbooking.domain.consts.LedgerStatus;
import dev.busbooking.domain.entities.PaymentLedgerEntry;
import dev.busbooking.support.InMemoryPaymentLedgerRepository;
import dev.busbooking.support.StubPaymentServiceProvider;
import dev.busbooking.support.StubPaymentServiceProvider.RefundCall;

class RefundIssuerTest {
	private InMemoryPaymentLedgerRepository ledger;
	private StubPaymentServiceProvider psp;
	private RefundIssuer issuer;

	@BeforeEach
	void setUp() {
		ledger = new InMemoryPaymentLedgerRepository();
		psp = new StubPaymentServiceProvider();
		issuer = new RefundIssuer(ledger, psp);
	}

	@Test
	void issuePendingSendsAbsoluteAmountToPspAndStampsTxnId() {
		ledger.seed(PaymentLedgerEntry.refund(1L, 10L, 150_000L, "TXN-IN-1", 1_000L));
		ledger.seed(PaymentLedgerEntry.refund(2L, 11L, 300_000L, "TXN-IN-2", 2_000L));
		ledger.seed(new PaymentLedgerEntry(3L, 12L, LedgerEntryType.REFUND_OUT, -200_000L, LedgerStatus.PENDING, "ALREADY-STAMPED", "TXN-IN-3", 500L, 500L));
		ledger.seed(PaymentLedgerEntry.payIn(4L, 13L, 100_000L, "TXN-IN-4", 500L));

		int issued = issuer.issuePending();

		assertEquals(2, issued);
		assertEquals(2, psp.refundCalls().size());
		assertEquals(new RefundCall(1L, "TXN-IN-1", 150_000L), psp.refundCalls().get(0));
		assertEquals(new RefundCall(2L, "TXN-IN-2", 300_000L), psp.refundCalls().get(1));
		assertEquals("REFUND-TXN-1", ledger.get(1L).orElseThrow().txnId());
		assertEquals("REFUND-TXN-2", ledger.get(2L).orElseThrow().txnId());
	}

	@Test
	void issuePendingContinuesBatchWhenSingleRefundFailsAtPsp() {
		ledger.seed(PaymentLedgerEntry.refund(1L, 10L, 100_000L, "TXN-1", 1_000L));
		ledger.seed(PaymentLedgerEntry.refund(2L, 11L, 200_000L, "TXN-2", 2_000L));
		ledger.seed(PaymentLedgerEntry.refund(3L, 12L, 250_000L, "TXN-3", 3_000L));
		ledger.seed(PaymentLedgerEntry.refund(4L, 13L, 300_000L, "TXN-4", 4_000L));
		psp.rejectRefundFor(2L, new RuntimeException("psp rejected"));
		psp.throwOnRefundFor(3L, new RuntimeException("psp network error"));

		int issued = issuer.issuePending();

		assertEquals(2, issued);
		assertEquals("REFUND-TXN-1", ledger.get(1L).orElseThrow().txnId());
		assertNull(ledger.get(2L).orElseThrow().txnId());
		assertNull(ledger.get(3L).orElseThrow().txnId());
		assertEquals("REFUND-TXN-4", ledger.get(4L).orElseThrow().txnId());
	}

	@Test
	void issuePendingDoesNotCountWhenPopulateTxnIdReturnsFalse() {
		ledger.seed(PaymentLedgerEntry.refund(1L, 10L, 100_000L, "TXN-1", 1_000L));
		ledger.seed(PaymentLedgerEntry.refund(2L, 11L, 200_000L, "TXN-2", 2_000L));
		ledger.failPopulateFor(1L);

		int issued = issuer.issuePending();

		assertEquals(1, issued);
		assertEquals(2, psp.refundCalls().size());
		assertNull(ledger.get(1L).orElseThrow().txnId());
		assertEquals("REFUND-TXN-2", ledger.get(2L).orElseThrow().txnId());
	}
}
