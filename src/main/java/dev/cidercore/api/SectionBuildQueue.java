package dev.cidercore.api;

import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Worker-pool build queue with a render-thread completion drain, the core replacement for Sodium's chunk build
 * executor as used by Voxy: heavy per-section work runs on worker threads, while uploads (which touch the GPU and
 * must stay on the render thread) are collected and executed by {@link #drain(int)} once per frame.
 *
 * <p>Submissions are best-effort: the queue never blocks the caller.</p>
 */
public final class SectionBuildQueue implements AutoCloseable {
	private final ExecutorService workers;
	private final ConcurrentLinkedQueue<Runnable> completions = new ConcurrentLinkedQueue<>();
	private final AtomicInteger inFlight = new AtomicInteger();
	private final AtomicInteger submitted = new AtomicInteger();
	private final AtomicInteger finished = new AtomicInteger();

	public SectionBuildQueue(final String name, final int threads) {
		AtomicInteger counter = new AtomicInteger();
		this.workers = Executors.newFixedThreadPool(Math.max(1, threads), runnable -> {
			Thread thread = new Thread(runnable, name + "-" + counter.incrementAndGet());
			thread.setDaemon(true);
			thread.setPriority(Thread.NORM_PRIORITY - 1);
			return thread;
		});
	}

	/** Runs {@code build} on a worker, then queues {@code completion} for the render thread. */
	public void submit(final Runnable build, final Runnable completion) {
		this.inFlight.incrementAndGet();
		this.submitted.incrementAndGet();
		this.workers.execute(() -> {
			try {
				build.run();
			} finally {
				this.finished.incrementAndGet();
				this.completions.add(completion);
			}
		});
	}

	/** Runs up to {@code budget} queued completions on the calling (render) thread; returns how many ran. */
	public int drain(final int budget) {
		int ran = 0;
		Runnable completion;
		while (ran < budget && (completion = this.completions.poll()) != null) {
			completion.run();
			this.inFlight.decrementAndGet();
			ran++;
		}
		return ran;
	}

	public int inFlight() {
		return this.inFlight.get();
	}

	public int submitted() {
		return this.submitted.get();
	}

	public int finished() {
		return this.finished.get();
	}

	@Override
	public void close() {
		this.workers.shutdownNow();
		try {
			this.workers.awaitTermination(1L, TimeUnit.SECONDS);
		} catch (InterruptedException interrupted) {
			Thread.currentThread().interrupt();
		}
	}
}
