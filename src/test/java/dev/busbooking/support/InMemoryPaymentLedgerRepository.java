package dev.busbooking.support;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import dev.busbooking.domain.consts.LedgerEntryType;
import dev.busbooking.domain.consts.LedgerStatus;
import dev.busbooking.domain.entities.Booking;
import dev.busbooking.domain.entities.PaymentLedgerEntry;
import dev.busbooking.domain.repos.durable.IPaymentLedgerRepository;

public class InMemoryPaymentLedgerRepository implements IPaymentLedgerRepository {
	private final Map<Long, PaymentLedgerEntry> entries = new LinkedHashMap<>();
	private final List<Booking> queuedRefundBookings = new ArrayList<>();
	private final Set<String> failFinalizeTxnIds = new HashSet<>();
	private final Set<Long> failPopulateLedgerIds = new HashSet<>();
	private boolean failNextCreate;
	private Object lastCreateTxContext;
	private int createCount;
	private int queueRefundCalls;

	public PaymentLedgerEntry seed(PaymentLedgerEntry entry) {
		entries.put(entry.id(), entry);
		return entry;
	}

	public void failFinalizeFor(String txnId) {
		failFinalizeTxnIds.add(txnId);
	}

	public void failPopulateFor(long ledgerId) {
		failPopulateLedgerIds.add(ledgerId);
	}

	public void failNextCreate() {
		failNextCreate = true;
	}

	public Object lastCreateTxContext() {
		return lastCreateTxContext;
	}

	public Optional<PaymentLedgerEntry> get(long ledgerId) {
		return Optional.ofNullable(entries.get(ledgerId));
	}

	public List<PaymentLedgerEntry> all() {
		return new ArrayList<>(entries.values());
	}

	public int size() {
		return entries.size();
	}

	public int createCount() {
		return createCount;
	}

	public int queueRefundCalls() {
		return queueRefundCalls;
	}

	public List<Booking> queuedRefundBookings() {
		return List.copyOf(queuedRefundBookings);
	}

	@Override
	public Optional<PaymentLedgerEntry> findByTxnId(Object existingTx, String txnId) {
		if (txnId == null) {
			return Optional.empty();
		}
		for (PaymentLedgerEntry entry : entries.values()) {
			if (txnId.equals(entry.txnId())) {
				return Optional.of(entry);
			}
		}
		return Optional.empty();
	}

	@Override
	public boolean create(Object txContext, PaymentLedgerEntry entry) {
		lastCreateTxContext = txContext;
		if (failNextCreate) {
			failNextCreate = false;
			return false;
		}
		if (entry.txnId() != null) {
			for (PaymentLedgerEntry existing : entries.values()) {
				if (entry.txnId().equals(existing.txnId())) {
					return false;
				}
			}
		}
		if (entry.refundingForTxnId() != null) {
			for (PaymentLedgerEntry existing : entries.values()) {
				if (entry.refundingForTxnId().equals(existing.refundingForTxnId())) {
					return false;
				}
			}
		}
		createCount++;
		entries.put(entry.id(), entry);
		return true;
	}

	@Override
	public boolean populateTxnIdFor(long ledgerId, String txnIdFromPsp, long updatedAt) {
		if (failPopulateLedgerIds.contains(ledgerId)) {
			return false;
		}
		PaymentLedgerEntry existing = entries.get(ledgerId);
		if (existing == null || existing.status() != LedgerStatus.PENDING || existing.txnId() != null) {
			return false;
		}
		entries.put(ledgerId, new PaymentLedgerEntry(
			existing.id(),
			existing.bookingId(),
			existing.entryType(),
			existing.amount(),
			existing.status(),
			txnIdFromPsp,
			existing.refundingForTxnId(),
			existing.createdAt(),
			updatedAt
		));
		return true;
	}

	@Override
	public List<PaymentLedgerEntry> findUnissuedRefunds(int limit) {
		List<PaymentLedgerEntry> refunds = new ArrayList<>();
		for (PaymentLedgerEntry entry : entries.values()) {
			if (entry.entryType() == LedgerEntryType.REFUND_OUT
				&& entry.status() == LedgerStatus.PENDING
				&& entry.txnId() == null) {
				refunds.add(entry);
			}
		}
		refunds.sort(Comparator.comparingLong(PaymentLedgerEntry::createdAt));
		if (limit > 0 && refunds.size() > limit) {
			return new ArrayList<>(refunds.subList(0, limit));
		}
		return refunds;
	}

	@Override
	public boolean finalizeTransaction(Object txContext, String txnId, LedgerStatus newStatus, long updatedAt) {
		if (txnId == null || failFinalizeTxnIds.contains(txnId)) {
			return false;
		}
		for (PaymentLedgerEntry entry : entries.values()) {
			if (txnId.equals(entry.txnId()) && entry.status() == LedgerStatus.PENDING) {
				entries.put(entry.id(), new PaymentLedgerEntry(
					entry.id(),
					entry.bookingId(),
					entry.entryType(),
					entry.amount(),
					newStatus,
					entry.txnId(),
					entry.refundingForTxnId(),
					entry.createdAt(),
					updatedAt
				));
				return true;
			}
		}
		return false;
	}

	@Override
	public void queueRefundsWithTransact(Object txContext, long now, Collection<Booking> cancelledBookings) {
		queueRefundCalls++;
		if (cancelledBookings != null && !cancelledBookings.isEmpty()) {
			queuedRefundBookings.addAll(cancelledBookings);
		}
	}
}
