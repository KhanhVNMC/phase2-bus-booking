package dev.busbooking.composition;

import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

// Repeater.java, remember it folks?
public class Repeater implements AutoCloseable {
	private static final int POOL_SIZE = 2;
	private static final long SHUTDOWN_GRACE_SECONDS = 10;
	
	private final ScheduledExecutorService scheduler = Executors.newScheduledThreadPool(POOL_SIZE, task -> {
		Thread thread = new Thread(task, "ri-pít-tơ");
		thread.setDaemon(true);
		return thread;
	});
	
	// first run is one period after the call, not right away (let the server finish booting)
	public void repeatEvery(String jobName, long periodMs, Runnable job) {
		if (periodMs <= 0) {
			throw new IllegalArgumentException(jobName + " period must be positive, got " + periodMs + "ms");
		}
		this.scheduler.scheduleWithFixedDelay(() -> {
			// a throw out of here silently cancels every future run, so nothing gets out
			try {
				job.run();
			} catch (Throwable e) {
				System.err.println("[repeater] " + jobName + " failed, retrying next period:");
				e.printStackTrace();
			}
		}, periodMs, periodMs, TimeUnit.MILLISECONDS);
		System.out.println("[system] Repeater: " + jobName + " every " + periodMs + "ms");
	}
	
	// lets a run in flight finish (it is probably mid transaction), close this BEFORE the database
	@Override
	public void close() {
		this.scheduler.shutdown();
		try {
			if (!this.scheduler.awaitTermination(SHUTDOWN_GRACE_SECONDS, TimeUnit.SECONDS)) {
				this.scheduler.shutdownNow();
			}
		} catch (InterruptedException e) {
			this.scheduler.shutdownNow();
			Thread.currentThread().interrupt();
		}
	}
}
