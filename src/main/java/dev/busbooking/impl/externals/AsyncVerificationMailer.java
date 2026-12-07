package dev.busbooking.impl.externals;

import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import dev.busbooking.domain.externals.IVerificationMailer;
import dev.busbooking.domain.settings.IMailSettings;

public class AsyncVerificationMailer implements IVerificationMailer, AutoCloseable {
	private static final long DEFAULT_BASE_BACKOFF_MS = 500;
	private static final long DEFAULT_SHUTDOWN_TIMEOUT_MS = 3_000;
	private static final long POLL_TIMEOUT_MS = 50;

	private final IVerificationMailer delegate;
	private final int maxRetries;
	private final long baseBackoffMs;
	private final long shutdownTimeoutMs;
	private final BlockingQueue<MailTask> queue;
	private final AtomicBoolean closed = new AtomicBoolean(false);
	private final Thread worker;

	public AsyncVerificationMailer(IVerificationMailer delegate, IMailSettings settings) {
		this(
			delegate,
			requireSettings(settings).getMailMaxRetries(),
			settings.getMailQueueCapacity(),
			DEFAULT_BASE_BACKOFF_MS,
			DEFAULT_SHUTDOWN_TIMEOUT_MS
		);
	}

	AsyncVerificationMailer(
		IVerificationMailer delegate, int maxRetries, int queueCapacity, long baseBackoffMs, long shutdownTimeoutMs
	) {
		if (delegate == null) {
			throw new IllegalArgumentException("Delegate mailer is required");
		}
		if (maxRetries < 0) {
			throw new IllegalArgumentException("MAIL_MAX_RETRIES cannot be negative");
		}
		if (queueCapacity <= 0) {
			throw new IllegalArgumentException("MAIL_QUEUE_CAPACITY must be positive");
		}
		if (baseBackoffMs < 0 || shutdownTimeoutMs < 0) {
			throw new IllegalArgumentException("Backoff and shutdown timeouts cannot be negative");
		}
		this.delegate = delegate;
		this.maxRetries = maxRetries;
		this.baseBackoffMs = baseBackoffMs;
		this.shutdownTimeoutMs = shutdownTimeoutMs;
		this.queue = new LinkedBlockingQueue<>(queueCapacity);
		this.worker = new Thread(this::runWorker, "mail-sender");
		this.worker.setDaemon(true);
		this.worker.start();
	}

	@Override
	public void sendVerificationCode(String email, String code, int validMinutes) {
		if (this.closed.get()) {
			System.err.println("[MAIL] mailer is closed, dropping verification mail to " + email);
			return;
		}
		if (!this.queue.offer(new MailTask(email, code, validMinutes))) {
			System.err.println("[MAIL] queue is full, dropping verification mail to " + email);
		}
	}

	@Override
	public void close() {
		if (!this.closed.compareAndSet(false, true)) {
			return;
		}
		// let the worker drain in-flight and queued mails briefly before forcing an interrupt
		try {
			this.worker.join(this.shutdownTimeoutMs);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		}
		if (this.worker.isAlive()) {
			this.worker.interrupt();
			try {
				this.worker.join(500);
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			}
		}
	}

	private void runWorker() {
		while (!Thread.currentThread().isInterrupted() && (!this.closed.get() || !this.queue.isEmpty())) {
			MailTask task;
			try {
				task = this.queue.poll(POLL_TIMEOUT_MS, TimeUnit.MILLISECONDS);
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
				break;
			}
			if (task != null) {
				deliverWithRetry(task);
			}
		}
	}

	private void deliverWithRetry(MailTask task) {
		int maxAttempts = this.maxRetries + 1;
		for (int attempt = 1; attempt <= maxAttempts; ++attempt) {
			try {
				this.delegate.sendVerificationCode(task.email(), task.code(), task.validMinutes());
				return;
			} catch (RuntimeException e) {
				if (attempt == maxAttempts) {
					// never log the OTP code
					System.err.println(
						"[MAIL] failed to send verification mail to " + task.email()
						+ " after " + attempt + " attempts: " + e.getMessage()
					);
					return;
				}
				long delayMs = this.baseBackoffMs << Math.min(attempt - 1, 10);
				if (delayMs > 0) {
					long jitterMs = ThreadLocalRandom.current().nextLong(Math.max(1, delayMs / 4));
					try {
						Thread.sleep(delayMs + jitterMs);
					} catch (InterruptedException ie) {
						Thread.currentThread().interrupt();
						return;
					}
				} else if (Thread.currentThread().isInterrupted()) {
					return;
				}
			}
		}
	}

	private static IMailSettings requireSettings(IMailSettings settings) {
		if (settings == null) {
			throw new IllegalArgumentException("Mail settings are required");
		}
		return settings;
	}

	private record MailTask(String email, String code, int validMinutes) {}
}
