package dev.busbooking.domain.repos.durable;

import java.util.function.Consumer;
import java.util.function.Function;

public interface ITransactionExecutor {
	// void* = EntityManager
	<T> T openAtomicTx(Function<Object, T> work);
	
	void openAtomicTxV(Consumer<Object> work);
}