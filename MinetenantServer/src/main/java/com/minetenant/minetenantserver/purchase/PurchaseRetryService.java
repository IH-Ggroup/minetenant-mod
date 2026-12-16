package com.minetenant.minetenantserver.purchase;

import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.DoubleSupplier;
import java.util.function.LongSupplier;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.minetenant.minetenantserver.network.PurchaseResult;
import com.minetenant.minetenantserver.network.PurchaseResultCode;

/**
 * 購入が結果不明(UNKNOWN)のときだけ、同じrequestId・productIdで確認し直す。
 * 手順は、有限回のGET照会(backoff付き)→ それでも不明なら同じ要求のPOSTを1回だけ再送。
 * Honoが冪等なので、どちらも同じ取引を取得するだけで新しい取引は作らない。
 * 上限に達したら UNKNOWN で止まり、自動では再送しない。
 */
class PurchaseRetryService implements PurchaseService {

    private static final Logger LOGGER = LoggerFactory.getLogger("minetenantserver");

    private final PurchaseService delegate;
    private final PurchaseLookup lookup;
    private final RetryScheduler scheduler;
    private final RetryPolicy policy;
    private final LongSupplier nanoClock;
    private final DoubleSupplier random;

    PurchaseRetryService(PurchaseService delegate, PurchaseLookup lookup, RetryScheduler scheduler, RetryPolicy policy,
            LongSupplier nanoClock, DoubleSupplier random) {
        this.delegate = delegate;
        this.lookup = lookup;
        this.scheduler = scheduler;
        this.policy = policy;
        this.nanoClock = nanoClock;
        this.random = random;
    }

    /** 1つの購入操作の再試行の状態。 */
    private record Operation(UUID buyer, String requestId, String productId, long startedNanos,
            CompletableFuture<PurchaseResult> result) {
    }

    @Override
    public CompletableFuture<PurchaseResult> purchase(UUID buyer, String requestId, String productId) {
        Operation operation = new Operation(buyer, requestId, productId, this.nanoClock.getAsLong(),
                new CompletableFuture<>());

        this.delegate.purchase(buyer, requestId, productId).whenComplete((value, error) -> {
            if (error == null && value != null && value.code() == PurchaseResultCode.UNKNOWN) {
                this.lookupAfterDelay(operation, 1);
            } else if (error != null) {
                operation.result().completeExceptionally(error);
            } else {
                operation.result().complete(value);
            }
        });

        return operation.result();
    }

    /** attempt回目(1から)の照会を、待ってから行う。上限を使い切ったらPOSTを再送する。 */
    private void lookupAfterDelay(Operation operation, int attempt) {
        if (attempt > this.policy.maxLookups()) {
            this.resend(operation);
            return;
        }

        try {
            this.scheduler.schedule(this.policy.delayBefore(attempt, this.random), () -> this.lookupNow(operation, attempt));
        } catch (RuntimeException e) {
            LOGGER.warn("Purchase retry could not be scheduled: requestId={}", operation.requestId(), e);
            operation.result().complete(PurchaseResult.of(PurchaseResultCode.UNKNOWN));
        }
    }

    private void lookupNow(Operation operation, int attempt) {
        if (this.giveUpIfOverBudget(operation)) {
            return;
        }

        LOGGER.info("Purchase lookup: requestId={}, attempt={}", operation.requestId(), attempt);
        CompletableFuture<PurchaseLookup.Result> lookupFuture;
        try {
            lookupFuture = this.lookup.lookup(operation.buyer(), operation.requestId(), operation.productId());
        } catch (RuntimeException e) {
            lookupFuture = CompletableFuture.failedFuture(e);
        }

        lookupFuture.whenComplete((result, error) -> {
            // 失敗や不正な応答は「まだ分からない」として次へ進む
            if (error == null && result instanceof PurchaseLookup.Settled settled) {
                operation.result().complete(settled.result());
            } else {
                this.lookupAfterDelay(operation, attempt + 1);
            }
        });
    }

    /** 照会で分からなかったとき、同じ要求を1回だけ再送する。 */
    private void resend(Operation operation) {
        if (this.giveUpIfOverBudget(operation)) {
            return;
        }

        LOGGER.info("Purchase resend: requestId={}", operation.requestId());
        CompletableFuture<PurchaseResult> resent;
        try {
            resent = this.delegate.purchase(operation.buyer(), operation.requestId(), operation.productId());
        } catch (RuntimeException e) {
            resent = CompletableFuture.failedFuture(e);
        }

        resent.whenComplete((value, error) -> {
            PurchaseResult result = error != null || value == null
                    ? PurchaseResult.of(PurchaseResultCode.UNKNOWN)
                    : value;
            if (result.code() == PurchaseResultCode.UNKNOWN) {
                LOGGER.warn("Purchase retry gave up: requestId={}", operation.requestId());
            }
            operation.result().complete(result);
        });
    }

    private boolean giveUpIfOverBudget(Operation operation) {
        long elapsed = this.nanoClock.getAsLong() - operation.startedNanos();
        if (elapsed < this.policy.totalBudget().toNanos()) {
            return false;
        }

        LOGGER.warn("Purchase retry gave up: requestId={}, reason=time budget", operation.requestId());
        operation.result().complete(PurchaseResult.of(PurchaseResultCode.UNKNOWN));
        return true;
    }
}
