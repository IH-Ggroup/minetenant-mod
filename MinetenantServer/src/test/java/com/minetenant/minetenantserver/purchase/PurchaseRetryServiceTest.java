package com.minetenant.minetenantserver.purchase;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import org.junit.jupiter.api.Test;

import com.minetenant.minetenantserver.network.PurchaseResult;
import com.minetenant.minetenantserver.network.PurchaseResultCode;

/** 実時間を待たず、差し替えたscheduler・時計・fakeのserviceで再試行の手順を確認する。 */
class PurchaseRetryServiceTest {

    private static final UUID BUYER = UUID.fromString("7e780d76-3a6c-4c68-a88f-9c379ba38fef");
    private static final String REQUEST_ID = "74e4951d-b909-4a9f-9db2-b1555b750b4f";
    private static final String PRODUCT_ID = "product-toolbag";
    private static final PurchaseLookup.Result PENDING = new PurchaseLookup.Pending();

    private record Call(UUID buyer, String requestId, String productId) {
    }

    private static final class Harness {
        final List<Call> posts = new ArrayList<>();
        final List<Call> lookups = new ArrayList<>();
        final Deque<CompletableFuture<PurchaseResult>> postResults = new ArrayDeque<>();
        final Deque<CompletableFuture<PurchaseLookup.Result>> lookupResults = new ArrayDeque<>();
        final List<Duration> delays = new ArrayList<>();
        final Deque<Runnable> tasks = new ArrayDeque<>();
        long nowNanos;
        boolean rejectSchedule;
        double randomValue;

        final PurchaseService delegate = (buyer, requestId, productId) -> {
            this.posts.add(new Call(buyer, requestId, productId));
            return this.postResults.removeFirst();
        };
        final PurchaseLookup lookup = (buyer, requestId, productId) -> {
            this.lookups.add(new Call(buyer, requestId, productId));
            return this.lookupResults.removeFirst();
        };
        final RetryScheduler scheduler = (delay, task) -> {
            if (this.rejectSchedule) {
                throw new IllegalStateException("scheduler stopped");
            }
            this.delays.add(delay);
            this.tasks.addLast(task);
        };

        PurchaseRetryService service(RetryPolicy policy) {
            return new PurchaseRetryService(this.delegate, this.lookup, this.scheduler, policy,
                    () -> this.nowNanos, () -> this.randomValue);
        }

        PurchaseRetryService service() {
            return this.service(RetryPolicy.DEFAULT);
        }

        void post(PurchaseResultCode code) {
            this.postResults.addLast(CompletableFuture.completedFuture(PurchaseResult.of(code)));
        }

        void lookup(PurchaseLookup.Result result) {
            this.lookupResults.addLast(CompletableFuture.completedFuture(result));
        }

        void runNext() {
            this.tasks.removeFirst().run();
        }
    }

    private static CompletableFuture<PurchaseResult> start(Harness h, PurchaseRetryService service) {
        return service.purchase(BUYER, REQUEST_ID, PRODUCT_ID);
    }

    @Test
    void resultsOtherThanUnknownAreReturnedWithoutRetry() {
        for (PurchaseResultCode code : List.of(PurchaseResultCode.ACCEPTED, PurchaseResultCode.SOLD_OUT,
                PurchaseResultCode.UNAVAILABLE, PurchaseResultCode.AUTH_FAILED, PurchaseResultCode.FAILED)) {
            Harness h = new Harness();
            h.post(code);

            assertEquals(code, start(h, h.service()).join().code());
            assertEquals(1, h.posts.size());
            assertTrue(h.lookups.isEmpty());
            assertTrue(h.tasks.isEmpty());
        }
    }

    @Test
    void lostResponseIsResolvedByLookup() {
        Harness h = new Harness();
        h.post(PurchaseResultCode.UNKNOWN);
        h.lookup(new PurchaseLookup.Settled(new PurchaseResult(PurchaseResultCode.ACCEPTED, "tx-1")));

        CompletableFuture<PurchaseResult> result = start(h, h.service());
        assertFalse(result.isDone());
        h.runNext();

        assertEquals(new PurchaseResult(PurchaseResultCode.ACCEPTED, "tx-1"), result.join());
        assertEquals(1, h.posts.size());
        assertEquals(List.of(new Call(BUYER, REQUEST_ID, PRODUCT_ID)), h.lookups);
    }

    @Test
    void lookupsBackOffAndStopWhenSettled() {
        Harness h = new Harness();
        h.post(PurchaseResultCode.UNKNOWN);
        h.lookup(PENDING);
        h.lookup(PENDING);
        h.lookup(new PurchaseLookup.Settled(PurchaseResult.of(PurchaseResultCode.SOLD_OUT)));

        CompletableFuture<PurchaseResult> result = start(h, h.service());
        h.runNext();
        h.runNext();
        h.runNext();

        assertEquals(PurchaseResultCode.SOLD_OUT, result.join().code());
        assertEquals(List.of(Duration.ofSeconds(1), Duration.ofSeconds(2), Duration.ofSeconds(4)), h.delays);
        assertEquals(1, h.posts.size());
    }

    @Test
    void postIsResentOnceWithTheSameRequestWhenLookupsStayPending() {
        Harness h = new Harness();
        h.post(PurchaseResultCode.UNKNOWN);
        h.lookup(PENDING);
        h.lookup(PENDING);
        h.lookup(PENDING);
        h.post(PurchaseResultCode.ACCEPTED);

        CompletableFuture<PurchaseResult> result = start(h, h.service());
        h.runNext();
        h.runNext();
        h.runNext();

        assertEquals(PurchaseResultCode.ACCEPTED, result.join().code());
        assertEquals(3, h.lookups.size());
        // 最初のPOSTと再送で、購入者・requestId・商品が同じ
        assertEquals(List.of(new Call(BUYER, REQUEST_ID, PRODUCT_ID), new Call(BUYER, REQUEST_ID, PRODUCT_ID)),
                h.posts);
        assertTrue(h.lookups.stream().allMatch(call -> call.equals(new Call(BUYER, REQUEST_ID, PRODUCT_ID))));
    }

    @Test
    void givesUpWithUnknownAfterTheResendAndSendsNothingMore() {
        Harness h = new Harness();
        h.post(PurchaseResultCode.UNKNOWN);
        h.lookup(PENDING);
        h.lookup(PENDING);
        h.lookup(PENDING);
        h.post(PurchaseResultCode.UNKNOWN);

        CompletableFuture<PurchaseResult> result = start(h, h.service());
        h.runNext();
        h.runNext();
        h.runNext();

        assertEquals(PurchaseResultCode.UNKNOWN, result.join().code());
        assertEquals(2, h.posts.size());
        assertEquals(3, h.lookups.size());
        assertTrue(h.tasks.isEmpty());
    }

    @Test
    void failedLookupsAreTreatedAsNotYetKnown() {
        Harness h = new Harness();
        h.post(PurchaseResultCode.UNKNOWN);
        h.lookupResults.addLast(CompletableFuture.failedFuture(new IllegalStateException("boom")));
        h.lookupResults.addLast(CompletableFuture.completedFuture(null));
        h.lookup(new PurchaseLookup.Settled(PurchaseResult.of(PurchaseResultCode.ACCEPTED)));

        CompletableFuture<PurchaseResult> result = start(h, h.service());
        h.runNext();
        h.runNext();
        h.runNext();

        assertEquals(PurchaseResultCode.ACCEPTED, result.join().code());
    }

    @Test
    void lookupThatThrowsIsTreatedAsNotYetKnown() {
        Harness h = new Harness();
        h.post(PurchaseResultCode.UNKNOWN);
        PurchaseLookup throwing = (buyer, requestId, productId) -> {
            throw new IllegalStateException("boom");
        };
        PurchaseRetryService service = new PurchaseRetryService(h.delegate, throwing, h.scheduler,
                RetryPolicy.DEFAULT, () -> h.nowNanos, () -> 0);
        h.post(PurchaseResultCode.ACCEPTED);

        CompletableFuture<PurchaseResult> result = start(h, service);
        h.runNext();
        h.runNext();
        h.runNext();

        assertEquals(PurchaseResultCode.ACCEPTED, result.join().code());
    }

    @Test
    void stopsWithUnknownWhenTheTimeBudgetIsUsedUp() {
        Harness h = new Harness();
        h.post(PurchaseResultCode.UNKNOWN);

        CompletableFuture<PurchaseResult> result = start(h, h.service());
        h.nowNanos = Duration.ofSeconds(40).toNanos();
        h.runNext();

        assertEquals(PurchaseResultCode.UNKNOWN, result.join().code());
        assertTrue(h.lookups.isEmpty());
        assertEquals(1, h.posts.size());
    }

    @Test
    void doesNotResendWhenTheBudgetRunsOutBeforeTheResend() {
        Harness h = new Harness();
        h.post(PurchaseResultCode.UNKNOWN);
        h.lookup(PENDING);
        h.lookup(PENDING);
        // 3回目の照会は、予算内で始まり、予算を超えてから終わる
        CompletableFuture<PurchaseLookup.Result> slow = new CompletableFuture<>();
        h.lookupResults.addLast(slow);

        CompletableFuture<PurchaseResult> result = start(h, h.service());
        h.runNext();
        h.runNext();
        h.nowNanos = Duration.ofSeconds(39).toNanos();
        h.runNext();
        h.nowNanos = Duration.ofSeconds(41).toNanos();
        slow.complete(PENDING);

        assertEquals(PurchaseResultCode.UNKNOWN, result.join().code());
        assertEquals(1, h.posts.size());
    }

    @Test
    void schedulerFailureEndsWithUnknown() {
        Harness h = new Harness();
        h.post(PurchaseResultCode.UNKNOWN);
        h.rejectSchedule = true;

        assertEquals(PurchaseResultCode.UNKNOWN, start(h, h.service()).join().code());
    }

    @Test
    void delayGetsJitterAndIsCapped() {
        RetryPolicy policy = new RetryPolicy(10, Duration.ofSeconds(1), Duration.ofSeconds(8),
                Duration.ofSeconds(40), 0.2);

        assertEquals(Duration.ofMillis(1200), policy.delayBefore(1, () -> 1.0));
        assertEquals(Duration.ofSeconds(1), policy.delayBefore(1, () -> 0.0));
        assertEquals(Duration.ofSeconds(8), policy.delayBefore(4, () -> 0.0));
        assertEquals(Duration.ofSeconds(8), policy.delayBefore(30, () -> 0.0));
    }

    @Test
    void exceptionalFirstResultIsPassedThroughWithoutRetry() {
        Harness h = new Harness();
        h.postResults.addLast(CompletableFuture.failedFuture(new IllegalStateException("boom")));

        CompletableFuture<PurchaseResult> result = start(h, h.service());

        assertTrue(result.isCompletedExceptionally());
        assertTrue(h.tasks.isEmpty());
    }
}
