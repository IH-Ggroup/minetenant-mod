package com.minetenant.minetenantserver.purchase;

import java.time.Duration;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;

import com.minetenant.minetenantserver.http.HonoApiClient;

/** Honoの購入に、結果不明時の再確認(GET照会→POST再送)を組み合わせる。 */
public final class RetryingPurchase {

    private final PurchaseService service;
    private final Duration controllerTimeout;
    private final ScheduledExecutorService executor;

    private RetryingPurchase(PurchaseService service, Duration controllerTimeout, ScheduledExecutorService executor) {
        this.service = service;
        this.controllerTimeout = controllerTimeout;
        this.executor = executor;
    }

    public static RetryingPurchase create(HonoApiClient client, Duration httpReadTimeout) {
        ScheduledExecutorService executor = Executors.newSingleThreadScheduledExecutor(runnable -> {
            Thread thread = new Thread(runnable, "minetenant-purchase-retry");
            thread.setDaemon(true);
            return thread;
        });
        RetryPolicy policy = RetryPolicy.DEFAULT;
        PurchaseService service = new PurchaseRetryService(new HonoPurchaseService(client),
                new HonoPurchaseLookup(client), RetryScheduler.of(executor), policy, System::nanoTime,
                Math::random);
        // 再確認を含めた全体より長く待つ。先に打ち切ると、通信中なのに「処理中」の記録が消える
        Duration timeout = PurchaseRequestController.timeoutFor(
                httpReadTimeout.plus(policy.totalBudget()).plus(httpReadTimeout));
        return new RetryingPurchase(service, timeout, executor);
    }

    public PurchaseService service() {
        return this.service;
    }

    /** PurchasePacketHandler に渡すtimeout。 */
    public Duration controllerTimeout() {
        return this.controllerTimeout;
    }

    public void close() {
        this.executor.shutdownNow();
    }
}
