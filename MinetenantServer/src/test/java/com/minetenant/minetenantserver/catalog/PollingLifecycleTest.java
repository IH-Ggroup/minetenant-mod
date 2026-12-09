package com.minetenant.minetenantserver.catalog;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

import org.junit.jupiter.api.Test;

import com.minetenant.minetenantserver.http.ApiResult;

class PollingLifecycleTest {

    private static final Duration INTERVAL = Duration.ofMillis(2500);

    /** 時間を手動で進めるfake。登録されたtaskを、進めた分だけperiodごとに実行する。 */
    static final class FakeScheduler implements PollScheduler {
        private Runnable task;
        private Duration period;
        private Duration elapsed = Duration.ZERO;
        private Duration lastRun = Duration.ZERO;
        int scheduleCount;
        boolean cancelled = true;

        @Override
        public Runnable scheduleAtFixedRate(Runnable task, Duration period) {
            this.task = task;
            this.period = period;
            this.lastRun = this.elapsed;
            this.cancelled = false;
            this.scheduleCount++;
            return () -> this.cancelled = true;
        }

        void advance(Duration d) {
            Duration target = elapsed.plus(d);
            while (!cancelled && lastRun.plus(period).compareTo(target) <= 0) {
                lastRun = lastRun.plus(period);
                elapsed = lastRun;
                task.run();
            }
            elapsed = target;
        }
    }

    private final ProductPollerTest.FakeFetcher fetcher = new ProductPollerTest.FakeFetcher();
    private final ProductCache cache = new ProductCache();
    private final ProductPoller poller = new ProductPoller(fetcher, cache, () -> Set.of("store-a"));
    private final FakeScheduler scheduler = new FakeScheduler();
    private final PollingLifecycle lifecycle = new PollingLifecycle(poller, scheduler, INTERVAL);

    private void completeAll() {
        List<String> ids = new ArrayList<>(fetcher.pending.keySet());
        ids.forEach(id -> fetcher.complete(id, List.of()));
    }

    @Test
    void startPollsImmediatelyThenEveryInterval() {
        lifecycle.start();
        assertEquals(1, fetcher.calls.size());
        completeAll();

        scheduler.advance(INTERVAL);
        assertEquals(2, fetcher.calls.size());
        completeAll();

        scheduler.advance(INTERVAL);
        assertEquals(3, fetcher.calls.size());
    }

    @Test
    void slowPollIsSkippedNotDuplicated() {
        lifecycle.start();

        scheduler.advance(Duration.ofSeconds(5));
        assertEquals(1, fetcher.calls.size());

        completeAll();
        scheduler.advance(INTERVAL);
        assertEquals(2, fetcher.calls.size());
    }

    @Test
    void stopStopsPolling() {
        lifecycle.start();
        completeAll();
        lifecycle.stop();

        scheduler.advance(Duration.ofSeconds(10));

        assertEquals(1, fetcher.calls.size());
        assertTrue(scheduler.cancelled);
    }

    @Test
    void stopTwiceIsSafe() {
        lifecycle.start();
        lifecycle.stop();
        lifecycle.stop();

        assertTrue(scheduler.cancelled);
    }

    @Test
    void stopWithoutStartIsSafe() {
        lifecycle.stop();
    }

    @Test
    void startAfterStopResumesPolling() {
        lifecycle.start();
        completeAll();
        lifecycle.stop();

        lifecycle.start();
        assertEquals(2, fetcher.calls.size());
        completeAll();
        scheduler.advance(INTERVAL);

        assertEquals(3, fetcher.calls.size());
    }

    @Test
    void startTwiceIsIgnored() {
        lifecycle.start();
        lifecycle.start();

        assertEquals(1, scheduler.scheduleCount);
        assertEquals(1, fetcher.calls.size());
    }

    @Test
    void staleResultAfterStopDoesNotUpdateCache() {
        lifecycle.start();
        lifecycle.stop();
        fetcher.pending.get("store-a").complete(new ApiResult.Success<>(List.of(
                new ProductSummary("p1", "store-a", "Name", 100, ProductStatus.AVAILABLE))));

        assertTrue(cache.get("store-a").isEmpty());
    }
}
