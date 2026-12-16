package com.minetenant.minetenantserver.purchase;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

import org.junit.jupiter.api.Test;

import com.minetenant.minetenantserver.network.PurchaseResult;
import com.minetenant.minetenantserver.network.PurchaseResultCode;

/** 再送や同時の要求で、購入serviceを二重に呼ばないことを確認する。 */
class PurchaseRequestControllerTest {

    private static final UUID BUYER = UUID.randomUUID();
    private static final UUID OTHER = UUID.randomUUID();

    /** 呼び出しを数え、結果をテストから完了させるservice。 */
    private static final class FakeService implements PurchaseService {
        final List<CompletableFuture<PurchaseResult>> calls = new CopyOnWriteArrayList<>();
        Supplier<CompletableFuture<PurchaseResult>> behavior = CompletableFuture::new;

        @Override
        public CompletableFuture<PurchaseResult> purchase(UUID buyer, String requestId, String productId) {
            CompletableFuture<PurchaseResult> future = this.behavior.get();
            this.calls.add(future);
            return future;
        }

        void completeLast(PurchaseResultCode code) {
            this.calls.get(this.calls.size() - 1).complete(PurchaseResult.of(code));
        }
    }

    private final FakeService service = new FakeService();
    private final PurchaseRequestController controller = new PurchaseRequestController(this.service);

    private static String newId() {
        return UUID.randomUUID().toString();
    }

    private static PurchaseResultCode await(CompletableFuture<PurchaseResult> future) {
        try {
            return future.get(5, TimeUnit.SECONDS).code();
        } catch (Exception e) {
            throw new AssertionError(e);
        }
    }

    private static CompletableFuture<PurchaseResult> accepted() {
        return CompletableFuture.completedFuture(PurchaseResult.of(PurchaseResultCode.ACCEPTED));
    }

    @Test
    void resendWhilePendingSharesResult() {
        String id = newId();
        CompletableFuture<PurchaseResult> first = controller.process(BUYER, id, "p1");
        CompletableFuture<PurchaseResult> second = controller.process(BUYER, id, "p1");

        assertFalse(first.isDone());
        assertFalse(second.isDone());
        service.completeLast(PurchaseResultCode.ACCEPTED);

        assertEquals(PurchaseResultCode.ACCEPTED, await(first));
        assertEquals(PurchaseResultCode.ACCEPTED, await(second));
        assertEquals(1, service.calls.size());
    }

    @Test
    void resendAfterCompletionReturnsSavedResult() {
        service.behavior = PurchaseRequestControllerTest::accepted;
        String id = newId();
        await(controller.process(BUYER, id, "p1"));

        assertEquals(PurchaseResultCode.ACCEPTED, await(controller.process(BUYER, id, "p1")));
        assertEquals(1, service.calls.size());
    }

    @Test
    void resendKeepsTransactionId() {
        service.behavior = () -> CompletableFuture
                .completedFuture(new PurchaseResult(PurchaseResultCode.ACCEPTED, "tx-1"));
        String id = newId();
        await(controller.process(BUYER, id, "p1"));

        assertEquals("tx-1", controller.process(BUYER, id, "p1").join().transactionId());
    }

    @Test
    void sameRequestIdForAnotherProductConflicts() {
        String id = newId();
        CompletableFuture<PurchaseResult> first = controller.process(BUYER, id, "p1");

        assertEquals(PurchaseResultCode.REQUEST_ID_CONFLICT, await(controller.process(BUYER, id, "p2")));
        service.completeLast(PurchaseResultCode.ACCEPTED);
        assertEquals(PurchaseResultCode.REQUEST_ID_CONFLICT, await(controller.process(BUYER, id, "p2")));

        assertEquals(PurchaseResultCode.ACCEPTED, await(first));
        assertEquals(PurchaseResultCode.ACCEPTED, await(controller.process(BUYER, id, "p1")));
        assertEquals(1, service.calls.size());
    }

    @Test
    void playersDoNotShareRecords() {
        String id = newId();
        CompletableFuture<PurchaseResult> mine = controller.process(BUYER, id, "p1");
        CompletableFuture<PurchaseResult> theirs = controller.process(OTHER, id, "p2");

        service.calls.get(0).complete(PurchaseResult.of(PurchaseResultCode.ACCEPTED));
        service.calls.get(1).complete(PurchaseResult.of(PurchaseResultCode.UNKNOWN));

        assertEquals(PurchaseResultCode.ACCEPTED, await(mine));
        assertEquals(PurchaseResultCode.UNKNOWN, await(theirs));
    }

    @Test
    void anotherRequestWhilePendingIsBusy() {
        controller.process(BUYER, newId(), "p1");
        String second = newId();

        assertEquals(PurchaseResultCode.BUSY, await(controller.process(BUYER, second, "p2")));
        service.completeLast(PurchaseResultCode.ACCEPTED);
        controller.process(BUYER, second, "p2");

        assertEquals(2, service.calls.size());
    }

    @Test
    void invalidInputIsRejectedAndNotRecorded() {
        String id = newId();
        List<CompletableFuture<PurchaseResult>> results = List.of(
                controller.process(null, id, "p1"),
                controller.process(BUYER, null, "p1"),
                controller.process(BUYER, "", "p1"),
                controller.process(BUYER, "123e4567-e89b-12d3-a456-426614174000", "p1"),
                controller.process(BUYER, "123E4567-E89B-42D3-A456-426614174000", "p1"),
                controller.process(BUYER, id, null),
                controller.process(BUYER, id, "../p1"),
                controller.process(BUYER, id, "a".repeat(65)));

        for (CompletableFuture<PurchaseResult> result : results) {
            assertEquals(PurchaseResultCode.INVALID_REQUEST, await(result));
        }
        assertEquals(0, service.calls.size());
        controller.process(BUYER, id, "p1");
        assertEquals(1, service.calls.size());
    }

    @Test
    void failureBecomesUnknownAndIsRecheckedOnlyOnce() {
        List<Supplier<CompletableFuture<PurchaseResult>>> failures = List.of(
                () -> CompletableFuture.failedFuture(new IllegalStateException("boom")),
                () -> {
                    throw new IllegalStateException("boom");
                },
                () -> null,
                () -> CompletableFuture.completedFuture(null));

        for (Supplier<CompletableFuture<PurchaseResult>> failure : failures) {
            AtomicInteger count = new AtomicInteger();
            PurchaseRequestController target = new PurchaseRequestController((buyer, requestId, productId) -> {
                count.incrementAndGet();
                return failure.get();
            });
            String id = newId();

            assertEquals(PurchaseResultCode.UNKNOWN, await(target.process(BUYER, id, "p1")));
            assertEquals(1, count.get());
            // 結果不明は、同じ要求の再送で1回だけ確認し直す
            assertEquals(PurchaseResultCode.UNKNOWN, await(target.process(BUYER, id, "p1")));
            assertEquals(2, count.get());
            // 2回目以降は保存した結果を返し、serviceを呼ばない
            assertEquals(PurchaseResultCode.UNKNOWN, await(target.process(BUYER, id, "p1")));
            assertEquals(PurchaseResultCode.UNKNOWN, await(target.process(BUYER, id, "p1")));
            assertEquals(2, count.get());
        }
    }

    @Test
    void timeoutIsAlwaysLongerThanHttpReadTimeout() {
        assertEquals(PurchaseRequestController.TIMEOUT,
                PurchaseRequestController.timeoutFor(Duration.ofSeconds(1)));
        assertEquals(Duration.ofSeconds(35), PurchaseRequestController.timeoutFor(Duration.ofSeconds(30)));
    }

    @Test
    void lateSuccessAfterTimeoutDoesNotChangeTheRecordUntilRechecked() {
        PurchaseRequestController quick = new PurchaseRequestController(service, Duration.ofMillis(50));
        String id = newId();

        assertEquals(PurchaseResultCode.UNKNOWN, await(quick.process(BUYER, id, "p1")));
        service.completeLast(PurchaseResultCode.ACCEPTED);

        // 遅れて届いた成功は記録を変えない。再送は確認し直しになり、そのserviceの結果を返す
        service.behavior = PurchaseRequestControllerTest::accepted;
        assertEquals(PurchaseResultCode.ACCEPTED, await(quick.process(BUYER, id, "p1")));
        assertEquals(2, service.calls.size());
    }

    @Test
    void recheckAfterUnknownCallsTheServiceWithTheSameRequest() {
        List<String> seen = new CopyOnWriteArrayList<>();
        AtomicInteger count = new AtomicInteger();
        PurchaseRequestController target = new PurchaseRequestController((buyer, requestId, productId) -> {
            seen.add(buyer + "/" + requestId + "/" + productId);
            return count.incrementAndGet() == 1
                    ? CompletableFuture.completedFuture(PurchaseResult.of(PurchaseResultCode.UNKNOWN))
                    : accepted();
        });
        String id = newId();

        assertEquals(PurchaseResultCode.UNKNOWN, await(target.process(BUYER, id, "p1")));
        assertEquals(PurchaseResultCode.ACCEPTED, await(target.process(BUYER, id, "p1")));
        assertEquals(PurchaseResultCode.ACCEPTED, await(target.process(BUYER, id, "p1")));

        assertEquals(2, count.get());
        assertEquals(seen.get(0), seen.get(1));
    }

    @Test
    void immediateCompletionDoesNotLeavePending() {
        service.behavior = PurchaseRequestControllerTest::accepted;

        assertEquals(PurchaseResultCode.ACCEPTED, await(controller.process(BUYER, newId(), "p1")));
        assertEquals(PurchaseResultCode.ACCEPTED, await(controller.process(BUYER, newId(), "p2")));
    }

    @Test
    void callerCannotChangeSavedResult() {
        String id = newId();
        controller.process(BUYER, id, "p1").cancel(true);
        controller.process(BUYER, id, "p1").complete(PurchaseResult.of(PurchaseResultCode.BUSY));
        service.completeLast(PurchaseResultCode.ACCEPTED);

        assertEquals(PurchaseResultCode.ACCEPTED, await(controller.process(BUYER, id, "p1")));
        assertEquals(1, service.calls.size());
    }

    @Test
    void oldestCompletedRecordIsEvictedPerPlayer() {
        service.behavior = PurchaseRequestControllerTest::accepted;
        List<String> ids = new ArrayList<>();
        for (int i = 0; i <= PurchaseRequestController.MAX_COMPLETED_PER_PLAYER; i++) {
            ids.add(newId());
            await(controller.process(BUYER, ids.get(i), "p1"));
        }
        int calls = service.calls.size();

        await(controller.process(BUYER, ids.get(1), "p1"));
        assertEquals(calls, service.calls.size());
        await(controller.process(BUYER, ids.get(0), "p1"));
        assertEquals(calls + 1, service.calls.size());
    }

    @Test
    void oldestCompletedRecordIsEvictedGlobally() {
        UUID waiting = UUID.randomUUID();
        String waitingId = newId();
        controller.process(waiting, waitingId, "p1");

        service.behavior = PurchaseRequestControllerTest::accepted;
        List<UUID> buyers = new ArrayList<>();
        List<String> ids = new ArrayList<>();
        for (int i = 0; i <= PurchaseRequestController.MAX_COMPLETED_TOTAL; i++) {
            buyers.add(UUID.randomUUID());
            ids.add(newId());
            await(controller.process(buyers.get(i), ids.get(i), "p1"));
        }
        int calls = service.calls.size();

        await(controller.process(buyers.get(1), ids.get(1), "p1"));
        assertFalse(controller.process(waiting, waitingId, "p1").isDone());
        assertEquals(calls, service.calls.size());
        await(controller.process(buyers.get(0), ids.get(0), "p1"));
        assertEquals(calls + 1, service.calls.size());
    }

    @Test
    void concurrentResendCallsServiceOnce() throws Exception {
        String id = newId();
        ExecutorService threads = Executors.newFixedThreadPool(16);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<CompletableFuture<PurchaseResult>>> submitted = new ArrayList<>();
        try {
            for (int i = 0; i < 16; i++) {
                submitted.add(threads.submit(() -> {
                    start.await();
                    return controller.process(BUYER, id, "p1");
                }));
            }
            start.countDown();
            List<CompletableFuture<PurchaseResult>> results = new ArrayList<>();
            for (Future<CompletableFuture<PurchaseResult>> future : submitted) {
                results.add(future.get(5, TimeUnit.SECONDS));
            }
            service.completeLast(PurchaseResultCode.ACCEPTED);

            for (CompletableFuture<PurchaseResult> result : results) {
                assertEquals(PurchaseResultCode.ACCEPTED, await(result));
            }
            assertEquals(1, service.calls.size());
        } finally {
            threads.shutdownNow();
        }
    }

    @Test
    void newPurchaseIsRefusedWhileTooManyAreUnresolvedAndNothingIsSent() {
        AtomicInteger count = new AtomicInteger();
        PurchaseRequestController target = new PurchaseRequestController((buyer, requestId, productId) -> {
            count.incrementAndGet();
            return CompletableFuture.completedFuture(PurchaseResult.of(PurchaseResultCode.UNKNOWN));
        });
        List<String> ids = new ArrayList<>();

        for (int i = 0; i < PurchaseRequestController.MAX_UNRESOLVED_PER_PLAYER; i++) {
            String id = newId();
            ids.add(id);
            assertEquals(PurchaseResultCode.UNKNOWN, await(target.process(BUYER, id, "p1")));
        }

        assertEquals(PurchaseResultCode.UNAVAILABLE, await(target.process(BUYER, newId(), "p1")));
        assertEquals(PurchaseResultCode.UNAVAILABLE, await(target.process(BUYER, newId(), "p2")));
        assertEquals(PurchaseResultCode.UNKNOWN, await(target.process(BUYER, ids.get(0), "p1")));
        assertEquals(PurchaseRequestController.MAX_UNRESOLVED_PER_PLAYER + 1, count.get());
    }
}
