package com.minetenant.minetenantserver.purchase;

import java.time.Duration;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;

import com.minetenant.minetenantserver.http.HonoApiClient;

/** Honoの購入に、結果不明時の再確認(GET照会→POST再送)と、未解決操作の保存を組み合わせる。 */
public final class RetryingPurchase {

    private final PurchaseRequestController controller;
    private final ScheduledExecutorService executor;

    private RetryingPurchase(PurchaseRequestController controller, ScheduledExecutorService executor) {
        this.controller = controller;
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
        return new RetryingPurchase(new PurchaseRequestController(service, timeout), executor);
    }

    /** PurchasePacketHandler に渡す、購入要求の受付。 */
    public PurchaseRequestController controller() {
        return this.controller;
    }

    public void close() {
        this.executor.shutdownNow();
    }
}
