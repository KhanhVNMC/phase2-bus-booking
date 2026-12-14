package dev.busbooking.impl.entities.durable;

import dev.busbooking.contracts.DatabaseEntityObject;
import dev.busbooking.domain.consts.LedgerEntryType;
import dev.busbooking.domain.consts.LedgerStatus;
import dev.busbooking.domain.entities.PaymentLedgerEntry;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Entity
@Table(name = "payment_ledger", indexes = {
	@Index(name = "idx_payment_ledger_booking", columnList = "booking_id")
}, uniqueConstraints = {
	// if there's sổ cái, where's sổ đực
	@UniqueConstraint(name = "uq_payment_ledger_txn_id", columnNames = "txn_id"),
	@UniqueConstraint(name = "uq_payment_ledger_refunding_for_txn_id", columnNames = "refunding_for_txn_id")
})
@Getter @Setter
@NoArgsConstructor
public class PaymentLedgerEntity implements DatabaseEntityObject {
	@Id
	@Column(name = "ledger_id")
	private long id;
	
	@Setter(AccessLevel.NONE)
	@Column(name = "booking_id", nullable = false)
	private long bookingId;
	
	@Setter(AccessLevel.NONE)
	@Enumerated(EnumType.STRING)
	@Column(name = "entry_type", nullable = false)
	private LedgerEntryType entryType;
	
	@Setter(AccessLevel.NONE)
	@Column(name = "amount", nullable = false)
	private long amount;
	
	@Enumerated(EnumType.STRING)
	@Column(name = "status", nullable = false)
	private LedgerStatus status;
	
	@Setter(AccessLevel.NONE)
	@Column(name = "txn_id", nullable = true)
	private String txnId; // at most one ledger per txnId
	
	@Setter(AccessLevel.NONE)
	@Column(name = "refunding_for_txn_id", nullable = true)
	private String refundingForTxnId; // only for refunds, this points to the txn that led to this refund
	
	@Setter(AccessLevel.NONE)
	@Column(name = "created_at", nullable = false)
	private long createdAt;
	
	@Column(name = "updated_at", nullable = false)
	private long updatedAt;
	
	public static PaymentLedgerEntity fromModel(PaymentLedgerEntry model) {
		var entity = new PaymentLedgerEntity();
		entity.id = model.id();
		entity.bookingId = model.bookingId();
		entity.entryType = model.entryType();
		entity.amount = model.amount();
		entity.status = model.status();
		entity.txnId = model.txnId();
		entity.refundingForTxnId = model.refundingForTxnId();
		entity.createdAt = model.createdAt();
		entity.updatedAt = model.updatedAt();
		return entity;
	}
	
	public PaymentLedgerEntry toModel() {
		return new PaymentLedgerEntry(
			id, bookingId, entryType, amount, status,
			txnId, refundingForTxnId, createdAt, updatedAt
		);
	}
}