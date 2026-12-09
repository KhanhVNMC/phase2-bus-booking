package dev.busbooking.impl.repos.durable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.hibernate.exception.ConstraintViolationException;

import dev.busbooking.bootstrap.HibernateRuntime;
import dev.busbooking.domain.consts.LedgerEntryType;
import dev.busbooking.domain.consts.LedgerStatus;
import dev.busbooking.domain.entities.Booking;
import dev.busbooking.domain.entities.PaymentLedgerEntry;
import dev.busbooking.domain.repos.durable.IPaymentLedgerRepository;
import dev.busbooking.impl.entities.durable.PaymentLedgerEntity;
import dev.busbooking.utils.Snowflake;
import jakarta.persistence.EntityManager;

public class JPAPaymentLedgerRepository implements IPaymentLedgerRepository {
	private final HibernateRuntime runtime;
	
	public JPAPaymentLedgerRepository(HibernateRuntime runtime) {
		this.runtime = runtime;
	}
	
	@Override
	public Optional<PaymentLedgerEntry> findByTxnId(Object existingTx, String txnId) {
		if (txnId == null) {
			return Optional.empty();
		}
		return runtime.readWith(existingTx, man -> {
			var query = man.createQuery(
				"SELECT p FROM PaymentLedgerEntity p WHERE p.txnId = :txnId", 
				PaymentLedgerEntity.class
			);
			query.setParameter("txnId", txnId);
			List<PaymentLedgerEntity> matchingTrips = query.getResultList();
			return matchingTrips.isEmpty() ? Optional.empty() : Optional.of(matchingTrips.getFirst().toModel());
		});
	}
	
	@Override
	public boolean create(PaymentLedgerEntry entry) {
		try {
			return this.runtime.transact(man -> {
				man.persist(PaymentLedgerEntity.fromModel(entry));
				return true;
			});
		} catch (ConstraintViolationException e) {
			return false;
		}
	}
	
	// only populate if its PENDING and it the txn_id is nil
	@Override
	public boolean populateTxnIdFor(long ledgerId, String txnIdFromPsp, long updatedAt) {
		return runtime.transact(man -> {
			int updated = man.createNativeQuery("""
				UPDATE payment_ledger
				SET txn_id = :txn_id, updated_at = :updated_at
				WHERE ledger_id = :ledger_id
				  AND status = 'PENDING'
				  AND txn_id IS NULL
			""")
			.setParameter("txn_id", txnIdFromPsp)
			.setParameter("updated_at", updatedAt)
			.setParameter("ledger_id", ledgerId)
			.executeUpdate();
			return updated == 1;
		});
	}
	
	@Override
	public List<PaymentLedgerEntry> findUnissuedRefunds(int limit) {
		return runtime.readWith(null, man -> {
			var query = man.createQuery("""
				SELECT p FROM PaymentLedgerEntity p
				WHERE p.entryType = :entryType
				  AND p.status = :status
				  AND p.txnId IS NULL
				ORDER BY p.createdAt ASC
			""", PaymentLedgerEntity.class);
			query.setParameter("entryType", LedgerEntryType.REFUND_OUT);
			query.setParameter("status", LedgerStatus.PENDING);
			query.setMaxResults(limit);
			List<PaymentLedgerEntry> refunds = new ArrayList<>();
			for (PaymentLedgerEntity entity : query.getResultList()) {
				refunds.add(entity.toModel());
			}
			return refunds;
		});
	}
	
	// only allow transitioning from PENDING -> SUCCEEDED or FAILED
	@Override
	public boolean finalizeTransaction(Object existingTx, String txnId, LedgerStatus newStatus, long updatedAt) {
		return runtime.transactJoining(existingTx, man -> {
			int updated = man.createNativeQuery("""
				UPDATE payment_ledger
				SET status = :new_status, updated_at = :updated_at
				WHERE txn_id = :txn_id AND status = 'PENDING'
			""")
			.setParameter("new_status", newStatus.name())
			.setParameter("updated_at", updatedAt)
			.setParameter("txn_id", txnId)
			.executeUpdate();
			return updated == 1;
		});
	}
	
	// txContext is EntityManager, but who am i to say you cant cast it to a phucking Long and explodes?
	// if you pass nonsense into transactJoining, it'd make a new transact instead
	@Override
	public void queueRefundsWithTransact(Object txContext, long now, Collection<Booking> cancelledBookings) {
		if (cancelledBookings == null || cancelledBookings.isEmpty()) {
			return;
		}
		runtime.<Void>transactJoining(txContext, man -> {
			List<Long> bookingIds = new ArrayList<>(cancelledBookings.size());
			for (Booking booking : cancelledBookings) {
				bookingIds.add(booking.id());
			}
			
			var payInTxnByBookingId = this.findSucceededPayInTxnIds(man, bookingIds);
			for (Booking booking : cancelledBookings) {
				String paidWithTxnId = payInTxnByBookingId.get(booking.id());
				if (paidWithTxnId == null) {
					continue; // got it for free -> nothing to refund
				}
				// write into the ledger, a sweeper will go and pick this up
				var entry = PaymentLedgerEntry.refund(
					Snowflake.get().nextId(),
					booking.id(),
					booking.totalAmount(),
					paidWithTxnId,
					now
				);
				man.persist(PaymentLedgerEntity.fromModel(entry));
			}
			return null;
		});
	}
	
	// batched finds, an id will map to NULL if they somehow got that ticket for FREE
	// either by a corrupt admin or a promo whatever
	private Map<Long, String> findSucceededPayInTxnIds(EntityManager man, Collection<Long> bookingIds) {
		if (bookingIds == null || bookingIds.size() == 0) {
			return Map.of();
		}
		var query = man.createQuery("""
			SELECT p.bookingId, p.txnId
			FROM PaymentLedgerEntity p
			WHERE p.bookingId IN :bookingIds
			  AND p.entryType = :entryType
			  AND p.status = :status
		""", Object[].class);
		query.setParameter("bookingIds", bookingIds);
		query.setParameter("entryType", LedgerEntryType.PAYMENT_IN);
		query.setParameter("status", LedgerStatus.SUCCEEDED);
		
		Map<Long, String> result = new HashMap<>(bookingIds.size());
		for (Object[] row : query.getResultList()) {
			long bookingId = ((Number) row[0]).longValue();
			String txnId = (String) row[1];
			result.put(bookingId, txnId);
		}
		return result;
	}
}
