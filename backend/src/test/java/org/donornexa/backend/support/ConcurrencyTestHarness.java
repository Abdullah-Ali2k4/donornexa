package org.donornexa.backend.support;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.LockSupport;

/**
 * Deterministic latch-based helper for two-thread database contention tests.
 */
public final class ConcurrencyTestHarness {
    private static final long WAIT_SECONDS = 10;

    private ConcurrencyTestHarness() {
    }

    public static <T> List<Outcome<T>> runConcurrently(Callable<T> first, Callable<T> second) throws Exception {
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            Future<Outcome<T>> firstFuture = executor.submit(() -> executeAtGate(ready, start, first));
            Future<Outcome<T>> secondFuture = executor.submit(() -> executeAtGate(ready, start, second));
            if (!ready.await(WAIT_SECONDS, TimeUnit.SECONDS)) {
                throw new AssertionError("Worker threads did not reach the start gate in time");
            }
            start.countDown();
            return List.of(
                    firstFuture.get(WAIT_SECONDS, TimeUnit.SECONDS),
                    secondFuture.get(WAIT_SECONDS, TimeUnit.SECONDS));
        }
    }

    public static void awaitContendedState(Thread thread, Duration timeout) {
        long deadlineNanos = System.nanoTime() + timeout.toNanos();
        while (System.nanoTime() < deadlineNanos) {
            Thread.State state = thread.getState();
            if (state == Thread.State.WAITING
                    || state == Thread.State.TIMED_WAITING
                    || state == Thread.State.BLOCKED) {
                return;
            }
            if (state == Thread.State.TERMINATED) {
                throw new AssertionError("Contending thread terminated before blocking on lock");
            }
            LockSupport.parkNanos(1_000_000L);
        }
        throw new AssertionError("Timed out waiting for thread to block on lock; state=" + thread.getState());
    }

    private static <T> Outcome<T> executeAtGate(CountDownLatch ready, CountDownLatch start, Callable<T> task) {
        ready.countDown();
        try {
            if (!start.await(WAIT_SECONDS, TimeUnit.SECONDS)) {
                return Outcome.failure(new IllegalStateException("Start gate timed out"));
            }
            return Outcome.success(task.call());
        } catch (Throwable error) {
            return Outcome.failure(error);
        }
    }

    public record Outcome<T>(T value, Throwable error) {
        public static <T> Outcome<T> success(T value) {
            return new Outcome<>(value, null);
        }

        public static <T> Outcome<T> failure(Throwable error) {
            return new Outcome<>(null, error);
        }

        public boolean isSuccess() {
            return error == null;
        }
    }
}
