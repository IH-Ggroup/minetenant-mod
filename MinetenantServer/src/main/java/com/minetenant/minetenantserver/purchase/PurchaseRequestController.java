package com.minetenant.minetenantserver.purchase;

import java.nio.file.Path;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.minetenant.minetenantserver.catalog.ProductDetailRequestProcessor;
import com.minetenant.minetenantserver.network.PurchaseResult;
import com.minetenant.minetenantserver.network.PurchaseResultCode;

/**
 * 購入要求を検証して PurchaseService に渡し、同じ要求の再送で二重に呼ばないようにする。
 * Minecraftのクラスには依存しない。複数のthreadから呼んでよい。
 * 結果不明(UNKNOWN)のあとは、同じrequestId・productIdの再要求に限り1回だけ確認し直す(2回目以降は保存した結果を返す)。
 * 記録はmemoryだけに持つため、Serverを再起動すると消える(最終的な二重購入の防止はHonoが担う)。
 * 結果不明の記録は上限でも消さず、溜まったら新しい購入を UNAVAILABLE で断る。
 */
public class PurchaseRequestController {

    private static final Logger LOGGER = LoggerFactory.getLogger("minetenantserver");

    /** 既定のtimeout。実運用ではHTTPのread-timeoutから {@link #timeoutFor} で決める。 */
    public static final Duration TIMEOUT = Duration.ofSeconds(15);
    /** HTTPのtimeoutより長く待つ余裕。 */
    private static final Duration HTTP_MARGIN = Duration.ofSeconds(5);
    public static final int MAX_COMPLETED_PER_PLAYER = 20;
    public static final int MAX_COMPLETED_TOTAL = 1000;
    /** 結果不明・処理中の操作の上限。消さない代わりに、達したら新しい購入を受け付けない。 */
    public static final int MAX_UNRESOLVED_PER_PLAYER = 20;
    public static final int MAX_UNRESOLVED_TOTAL = 1000;
    /** 確定した結果を残す期間。結果不明の記録は、Honoの保持期間が決まるまで時間では消さない。 */
    public static final Duration COMPLETED_RETENTION = Duration.ofMinutes(10);

    /** 小文字のUUID v4。 */
    private static final Pattern REQUEST_ID_FORMAT =
            Pattern.compile("[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}");

    private final PurchaseService service;
    private final Duration timeout;

    private final PendingPurchaseRegistry registry =
            new PendingPurchaseRegistry(MAX_COMPLETED_PER_PLAYER, MAX_COMPLETED_TOTAL,
                    MAX_UNRESOLVED_PER_PLAYER, MAX_UNRESOLVED_TOTAL, COMPLETED_RETENTION, System::nanoTime);

    public PurchaseRequestController(PurchaseService service) {
        this(service, TIMEOUT);
    }

    /**
     * 未解決の購入操作の保存先をつなぎ、保存済みの操作を読み込む。要求を受け付ける前に1回だけ呼ぶ。
     */
    public void attachStorage(Path file) {
        this.registry.attach(new JsonPendingPurchaseStore(file));
    }

    /**
     * HTTPのread-timeoutより長いtimeoutを返す。先にcontrollerが完了すると、通信が生きたまま
     * 「処理中」の記録が消え、同じplayerが別の購入を始められてしまうため。
     */
    public static Duration timeoutFor(Duration httpReadTimeout) {
        Duration derived = httpReadTimeout.plus(HTTP_MARGIN);
        return derived.compareTo(TIMEOUT) > 0 ? derived : TIMEOUT;
    }

    public PurchaseRequestController(PurchaseService service, Duration timeout) {
        this.service = service;
        this.timeout = timeout;
    }

    /**
     * @param buyer     Serverが接続中のplayerから取得したUUID
     * @param requestId Clientが購入確定1回につき1つ作るID
     * @param productId Clientから届いた商品ID
     */
    public CompletableFuture<PurchaseResult> process(UUID buyer, String requestId, String productId) {
        if (buyer == null || requestId == null || !REQUEST_ID_FORMAT.matcher(requestId).matches()
                || !ProductDetailRequestProcessor.isValidProductId(productId)) {
            return done(PurchaseResultCode.INVALID_REQUEST);
        }

        PendingPurchaseRegistry.Admission admission = this.registry.admit(buyer, requestId, productId);

        return switch (admission) {
            case PendingPurchaseRegistry.Existing existing -> existing.result();
            case PendingPurchaseRegistry.Conflict conflict -> done(PurchaseResultCode.REQUEST_ID_CONFLICT);
            case PendingPurchaseRegistry.Busy busy -> done(PurchaseResultCode.BUSY);
            // 結果不明の購入が溜まっている間は、新しい購入を送らない(送っていないので二重購入にならない)
            case PendingPurchaseRegistry.Rejected rejected -> done(PurchaseResultCode.UNAVAILABLE);
            case PendingPurchaseRegistry.Started started -> {
                // serviceの呼び出しと結果の通知は lock の外で行う
                this.execute(started.key(), started.operation());
                // 呼び出し側が保存した結果を書き換えられないよう、copyを返す
                yield started.operation().result().copy();
            }
        };
    }

    private void execute(PendingPurchaseRegistry.Key key, PendingPurchaseRegistry.Operation operation) {
        // serviceのfutureは変更せず、こちらのfutureへ写してtimeoutをかける
        CompletableFuture<PurchaseResult> outcome = new CompletableFuture<>();
        outcome.orTimeout(this.timeout.toMillis(), TimeUnit.MILLISECONDS)
                .whenComplete((value, error) -> this.finish(key, operation, value, error));

        try {
            this.service.purchase(key.buyer(), key.requestId(), operation.productId()).whenComplete((value, error) -> {
                if (error != null) {
                    outcome.completeExceptionally(error);
                } else {
                    outcome.complete(value);
                }
            });
        } catch (RuntimeException e) {
            // 例外の送出と、nullのfutureが返った場合
            outcome.completeExceptionally(e);
        }
    }

    private void finish(PendingPurchaseRegistry.Key key, PendingPurchaseRegistry.Operation operation,
            PurchaseResult value, Throwable error) {
        if (error != null) {
            LOGGER.error("Purchase service failed: requestId={}", key.requestId(), error);
        }

        // 失敗も完了として残す。結果不明は1回だけ確認し直せる(registryが判断する)
        PurchaseResult result = error != null || value == null
                ? PurchaseResult.of(PurchaseResultCode.UNKNOWN)
                : value;

        this.registry.complete(key, operation, result);
    }

    private static CompletableFuture<PurchaseResult> done(PurchaseResultCode code) {
        return CompletableFuture.completedFuture(PurchaseResult.of(code));
    }
}
