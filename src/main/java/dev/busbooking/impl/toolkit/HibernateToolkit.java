package dev.busbooking.impl.toolkit;

import java.util.function.Consumer;
import java.util.function.Function;

import org.hibernate.exception.ConstraintViolationException;

import dev.busbooking.domain.repos.durable.ITransactionExecutor;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import jakarta.persistence.EntityTransaction;

public class HibernateToolkit implements ITransactionExecutor {
	private EntityManagerFactory entityManagerFactory;
	
	public HibernateToolkit(EntityManagerFactory factory) {
		this.entityManagerFactory = factory;
	}
	
	// the violation can be wrapped a few times, so walk the tree
	// constraintName IS NULLABLE if you want to catch ANY constraint violation
	public static boolean isConstraintViolation(Throwable e, String constraintName) {
		Throwable cause = e;
		while (cause != null) {
			if (cause instanceof ConstraintViolationException vio) {
				if (constraintName != null) {
					return constraintName.equals(vio.getConstraintName());
				}
				return true;
			}
			cause = cause.getCause();
		}
		return false;
	}
	
	public static boolean isConstraintViolation(Throwable e) {
		return isConstraintViolation(e, null);
	}
	
	public <T> T find(Class<T> entityClass, Object primaryKey) {
		try (var entityManager = this.openEntityManager()) {
			return entityManager.find(entityClass, primaryKey);
		}
	}
	
	public <T> T grabQuickie(Function<EntityManager, T> grab) {
		try (var entityManager = this.openEntityManager()) {
			return grab.apply(entityManager);
		}
	}
	
	// all or nothing: commits if work returns, rolls back if it throws
	public <T> T transact(Function<EntityManager, T> work) {
		try (var entityManager = this.openEntityManager()) {
			EntityTransaction transaction = entityManager.getTransaction();
			transaction.begin();
			try {
				T result = work.apply(entityManager);
				transaction.commit();
				return result;
			} catch (RuntimeException e) {
				if (transaction.isActive()) {
					transaction.rollback();
				}
				throw e;
			}
		}
	}
	
	// dont use this for writes, use transact
	// if you pass in an existingTx, make sure to free it afterwards
	public <T> T readWith(Object existingTx, Function<EntityManager, T> work) {
		if (existingTx == null) {
			// open a new one for this
			try (var newMan = this.openEntityManager()) {
				return work.apply(newMan);
			}
		}
		if (existingTx instanceof EntityManager man) {
			return work.apply(man); // join the existing one
		}
		throw new IllegalArgumentException("existingTx must be an EntityManager, got " + existingTx.getClass());
	}
	
	// if existing == null -> create a new one like transact
	public <T> T transactJoining(Object existingTx, Function<EntityManager, T> work) {
		if (existingTx == null) {
			return this.transact(work);
		}
		if (existingTx instanceof EntityManager man) {
			return work.apply(man); // join the existing one
		}
		throw new IllegalArgumentException("existingTx must be an EntityManager, got " + existingTx.getClass());
	}
	
	public EntityManager openEntityManager() {
		return entityManagerFactory.createEntityManager();
	}
	
	@Override
	public <T> T openAtomicTx(Function<Object, T> work) {
		return this.transact(man -> work.apply(man));
	}
	
	@Override
	public void openAtomicTxV(Consumer<Object> work) {
		this.transact(man -> {
			work.accept(man);
			return null;
		});
	}
}
