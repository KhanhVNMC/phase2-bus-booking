package dev.busbooking.support;

import java.util.function.Consumer;
import java.util.function.Function;

import dev.busbooking.domain.repos.durable.ITransactionExecutor;

public class ImmediateTransactionExecutor implements ITransactionExecutor {
	private final Object txToken = new Object();
	private int txCount;

	public Object txToken() {
		return txToken;
	}

	public int txCount() {
		return txCount;
	}

	@Override
	public <T> T openAtomicTx(Function<Object, T> work) {
		txCount++;
		return work.apply(txToken);
	}

	@Override
	public void openAtomicTxV(Consumer<Object> work) {
		txCount++;
		work.accept(txToken);
	}
}
