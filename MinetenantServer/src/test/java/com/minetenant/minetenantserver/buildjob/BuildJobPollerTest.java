package com.minetenant.minetenantserver.buildjob;

import static org.junit.jupiter.api.Assertions.*;

import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;

import org.junit.jupiter.api.Test;

import com.minetenant.minetenantserver.catalog.PollScheduler;
import com.minetenant.minetenantserver.http.ApiError;
import com.minetenant.minetenantserver.http.PostOutcome;

class BuildJobPollerTest {

    static final class FakeScheduler implements PollScheduler {
        private Runnable task;
        boolean cancelled = true;

        @Override
        public Runnable scheduleAtFixedRate(Runnable task, Duration period) {
            this.task = task;
            this.cancelled = false;
            return () -> this.cancelled = true;
        }

        void tick() {
            if (!cancelled) {
                task.run();
            }
        }
    }

    static final class FakeClaim implements Supplier<CompletableFuture<PostOutcome<Optional<BuildJob>>>> {
        final Deque<CompletableFuture<PostOutcome<Optional<BuildJob>>>> pending = new ArrayDeque<>();
        int calls;
        RuntimeException thrown;

        @Override
        public CompletableFuture<PostOutcome<Optional<BuildJob>>> get() {
            calls++;
            if (thrown != null) {
                RuntimeException e = thrown;
                thrown = null;
                throw e;
            }
            var future = new CompletableFuture<PostOutcome<Optional<BuildJob>>>();
            pending.add(future);
            return future;
        }

        void complete(PostOutcome<Optional<BuildJob>> outcome) {
            pending.remove().complete(outcome);
        }

        void job(BuildJob job) {
            complete(new PostOutcome.Success<>(Optional.of(job)));
        }

        void empty() {
            complete(new PostOutcome.Success<>(Optional.empty()));
        }
    }

    private final FakeClaim claim = new FakeClaim();
    private final FakeScheduler scheduler = new FakeScheduler();
    private final List<BuildResult> results = new ArrayList<>();
    private final PendingBuildQueue queue = new PendingBuildQueue(new InMemoryBuildJobRecords(), results::add);
    private final BuildJobPoller poller = new BuildJobPoller(claim, queue, scheduler, Duration.ofSeconds(3));

    private static BuildJob job() {
        return PendingBuildQueueTest.job("j1", "t1");
    }

    @Test
    void data_nullは何もしない() {
        poller.start();
        claim.empty();
        assertEquals(Optional.empty(), queue.take());
    }

    @Test
    void jobをqueueへ入れ_再配送でも1件() {
        poller.start();
        claim.job(job());
        scheduler.tick();
        claim.job(job());
        assertTrue(queue.take().isPresent());
        assertEquals(Optional.empty(), queue.take());
    }

    @Test
    void claim中は次を送らない() {
        poller.start();
        scheduler.tick();
        scheduler.tick();
        assertEquals(1, claim.calls);
    }

    @Test
    void 認証エラーでpollを止め_startで再開する() {
        for (int status : new int[] { 401, 403 }) {
            poller.start();
            int before = claim.calls;
            claim.complete(new PostOutcome.BusinessError<>(status, null, null));
            assertTrue(scheduler.cancelled);
            scheduler.tick();
            assertEquals(before, claim.calls);
        }
    }

    @Test
    void 失敗は次の回でやり直す() {
        List<PostOutcome<Optional<BuildJob>>> failures = List.of(
                new PostOutcome.BusinessError<>(409, "BUILD_JOB_STATE_CONFLICT", null),
                new PostOutcome.Unknown<>(ApiError.Kind.SERVER_ERROR),
                new PostOutcome.Unknown<>(ApiError.Kind.TIMEOUT),
                new PostOutcome.NotSent<>(ApiError.Kind.AUTH_UNAVAILABLE));
        poller.start();
        for (var failure : failures) {
            int before = claim.calls;
            claim.complete(failure);
            scheduler.tick();
            assertEquals(before + 1, claim.calls);
        }
        claim.job(job());
        assertTrue(queue.take().isPresent());
    }

    @Test
    void claimが例外でも次の回は動く() {
        claim.thrown = new IllegalStateException("boom");
        poller.start();
        scheduler.tick();
        claim.pending.remove().completeExceptionally(new IllegalStateException("boom"));
        scheduler.tick();
        assertEquals(3, claim.calls);
    }

    @Test
    void 項目が欠けたjobは捨てる() {
        poller.start();
        claim.job(PendingBuildQueueTest.job("j1", null));
        assertEquals(Optional.empty(), queue.take());
        assertTrue(results.isEmpty());
    }

    @Test
    void 停止後の応答は反映しない() {
        poller.start();
        poller.stop();
        claim.job(job());
        assertEquals(Optional.empty(), queue.take());
        assertTrue(scheduler.cancelled);
    }

    @Test
    void 停止後に再開できる() {
        poller.start();
        poller.stop();
        poller.start();
        assertEquals(2, claim.calls);
        claim.pending.removeFirst();
        claim.job(job());
        assertTrue(queue.take().isPresent());
    }
}
