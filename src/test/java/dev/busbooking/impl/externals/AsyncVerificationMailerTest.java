package dev.busbooking.impl.externals;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;

import dev.busbooking.domain.externals.IVerificationMailer;

class AsyncVerificationMailerTest {

	@Test
	void retriesAndSucceedsOnThirdAttempt() throws Exception {
		AtomicInteger attempts = new AtomicInteger();
		AtomicReference<String> delivered = new AtomicReference<>();
		CountDownLatch done = new CountDownLatch(1);

		IVerificationMailer stub = (email, code, validMinutes) -> {
			if (attempts.incrementAndGet() < 3) {
				throw new RuntimeException("temporary smtp failure");
			}
			delivered.set(email + ":" + code + ":" + validMinutes);
			done.countDown();
		};

		try (var mailer = new AsyncVerificationMailer(stub, 3, 16, 10, 2_000)) {
			mailer.sendVerificationCode("user@example.com", "123456", 10);
			assertTrue(done.await(3, TimeUnit.SECONDS));
		}
		assertEquals(3, attempts.get());
		assertEquals("user@example.com:123456:10", delivered.get());
	}

	@Test
	void keepsWorkerAliveAfterExhaustingRetries() throws Exception {
		AtomicInteger failedAttempts = new AtomicInteger();
		AtomicInteger okAttempts = new AtomicInteger();
		CountDownLatch secondDelivered = new CountDownLatch(1);

		IVerificationMailer stub = (email, code, validMinutes) -> {
			if (email.equals("broken@example.com")) {
				failedAttempts.incrementAndGet();
				throw new RuntimeException("permanent smtp failure");
			}
			okAttempts.incrementAndGet();
			secondDelivered.countDown();
		};

		try (var mailer = new AsyncVerificationMailer(stub, 2, 16, 10, 2_000)) {
			mailer.sendVerificationCode("broken@example.com", "111111", 10);
			mailer.sendVerificationCode("next@example.com", "222222", 10);
			assertTrue(secondDelivered.await(3, TimeUnit.SECONDS));
		}
		assertEquals(3, failedAttempts.get());
		assertEquals(1, okAttempts.get());
	}

	@Test
	void closeDrainsPendingMailsAndDropsSubsequentOnes() throws Exception {
		CountDownLatch firstStarted = new CountDownLatch(1);
		CountDownLatch releaseFirst = new CountDownLatch(1);
		List<String> delivered = new CopyOnWriteArrayList<>();

		IVerificationMailer stub = (email, code, validMinutes) -> {
			if (email.equals("a@example.com")) {
				firstStarted.countDown();
				try {
					releaseFirst.await(2, TimeUnit.SECONDS);
				} catch (InterruptedException e) {
					Thread.currentThread().interrupt();
					return;
				}
			}
			delivered.add(email);
		};

		var mailer = new AsyncVerificationMailer(stub, 1, 16, 10, 2_000);
		mailer.sendVerificationCode("a@example.com", "100001", 10);
		assertTrue(firstStarted.await(2, TimeUnit.SECONDS));
		mailer.sendVerificationCode("b@example.com", "100002", 10);
		mailer.sendVerificationCode("c@example.com", "100003", 10);

		releaseFirst.countDown();
		mailer.close();
		mailer.sendVerificationCode("after@example.com", "100004", 10);

		assertEquals(List.of("a@example.com", "b@example.com", "c@example.com"), delivered);
	}
}
