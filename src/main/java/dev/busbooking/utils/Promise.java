package dev.busbooking.utils;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.locks.ReentrantLock;

/**
 * (C) 2026 gkvndev, All rights reserved.
 * Originally from CoralRift (dev.gkvn.coralrift), the author's personal project.
 * Do not use, copy or redistribute outside of this project without permission.
 * 
 * Yes, this code originates from SkySim too (sbs.skysim.core.utils)
 */
public class Promise<T> {
	private final ReentrantLock lock = new ReentrantLock();
	
	private final List<CheckedConsumer<T>> successHandlers = new ArrayList<>();
	private final List<CheckedConsumer<Exception>> errorHandlers = new ArrayList<>();
	
	private volatile boolean completed = false;
	private volatile boolean failed = false;
	
	/** The successful result value, if completed successfully. */
	private T value;
	/** The exception, if completed with failure. */
	private Exception error;
	
	/**
	 * Registers a success handler.
	 *
	 * @param runnable the handler to run with the resolved value
	 * @return this promise for chaining
	 */
	public Promise<T> then(CheckedConsumer<T> runnable) {
		return this.onSuccess(runnable);
	}
	
	/**
	 * Chains this promise to another promise.
	 *
	 * @param handler the handler to produce the next promise
	 * @param <R> the next result type
	 * @return the chained promise
	 */
	public <R> Promise<R> then(CheckedFunction<T, Promise<R>> handler) {
		Promise<R> nextPromise = new Promise<>();
		this.onSuccess(t -> {
			try {
				handler.apply(t).onSuccess(nextPromise::fulfill).except(nextPromise::reject);
			} catch (Exception e) {
				nextPromise.reject(e);
			}
		});
		this.except(nextPromise::reject);
		return nextPromise;
	}
	
	/**
	 * Chains this promise to a transformed value.
	 *
	 * @param handler the handler to transform the resolved value
	 * @param <R> the next result type
	 * @return the chained promise
	 */
	public <R> Promise<R> thenValue(CheckedFunction<T, R> handler) {
		Promise<R> nextPromise = new Promise<>();
		this.onSuccess(t -> {
			try {
				nextPromise.fulfill(handler.apply(t));
			} catch (Exception e) {
				nextPromise.reject(e);
			}
		});
		this.except(nextPromise::reject);
		return nextPromise;
	}
	
	/**
	 * Registers a success handler.
	 *
	 * @param handler the handler to run with the resolved value
	 * @return this promise for chaining
	 */
	public Promise<T> onSuccess(CheckedConsumer<T> handler) {
		lock.lock();
		try {
			if (!completed) {
				successHandlers.add(handler);
			} else if (!failed) {
				handler.accept(value);
			}
		} catch (Exception e) {
			reject(e);
		} finally {
			lock.unlock();
		}
		return this;
	}
	
	/**
	 * Registers an error handler.
	 *
	 * @param handler the handler to run with the failure exception
	 * @return this promise for chaining
	 */
	public Promise<T> except(CheckedConsumer<Exception> handler) {
		lock.lock();
		try {
			if (!completed) {
				errorHandlers.add(handler);
			} else if (failed) {
				handler.accept(error);
			}
		} catch (Exception e) {
			e.printStackTrace();
		} finally {
			lock.unlock();
		}
		return this;
	}
	
	/**
	 * Fulfills this promise with a result.
	 *
	 * @param result the resolved value
	 * @throws IllegalStateException if already completed
	 */
	public void fulfill(T result) {
		if (completed) {
			throw new IllegalStateException("[Promise] Promise already completed!");
		}
		lock.lock();
		try {
			this.completed = true;
			this.value = result;
			for (CheckedConsumer<T> handler : successHandlers) {
				handler.accept(result);
			}
		} catch (Exception e) {
			reject(e);
		} finally {
			successHandlers.clear();
			errorHandlers.clear();
			lock.unlock();
		}
	}
	
	/**
	 * Rejects this promise with an exception.
	 *
	 * @param exception the cause of the failure
	 * @throws IllegalStateException if already completed
	 */
	public void reject(Exception exception) {
		if (completed) {
			throw new IllegalStateException("[Promise] Promise already completed!");
		}
		lock.lock();
		try {
			this.completed = true;
			this.failed = true;
			this.error = exception;
			for (CheckedConsumer<Exception> handler : errorHandlers) {
				try {
					handler.accept(exception);
				} catch (Exception e) {
					e.printStackTrace();
				}
			}
		} finally {
			successHandlers.clear();
			errorHandlers.clear();
			lock.unlock();
		}
	}
	
	/**
	 * Waits for this promise to complete.
	 *
	 * @return the resolved value
	 * @throws RuntimeException if the promise fails or is interrupted
	 */
	public T await() {
		CompletableFuture<T> future = new CompletableFuture<>();
		
		onSuccess(future::complete);
		except(future::completeExceptionally);
		
		try {
			return future.get();
		} catch (Exception e) {
			throw new RuntimeException("[Promise] Await failed: " + e.getMessage(), e);
		}
	}
	
	/**
	 * Creates an already fulfilled promise.
	 *
	 * @param resolved the resolved value
	 * @param <T> the result type
	 * @return the fulfilled promise
	 */
	public static <T> Promise<T> resolved(T resolved) {
		Promise<T> p = new Promise<T>();
		p.fulfill(resolved);
		return p;
	}
	
	/**
	 * Creates an already rejected promise.
	 *
	 * @param e the cause of the failure
	 * @param <T> the result type
	 * @return the rejected promise
	 */
	public static <T> Promise<T> rejected(Exception e) {
		Promise<T> p = new Promise<>();
		p.reject(e);
		return p;
	}
}
