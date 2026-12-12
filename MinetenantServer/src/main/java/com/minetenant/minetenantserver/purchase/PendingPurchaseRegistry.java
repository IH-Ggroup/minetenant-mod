package com.minetenant.minetenantserver.purchase;

import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import com.minetenant.minetenantserver.network.PurchaseResultCode;

/**
 * 購入操作(player UUID + requestId)の処理中・完了の記録を持つ。
 * 重複の判定と上限の管理だけを行い、serviceの呼び出しは行わない。複数のthreadから呼んでよい。
 * 記録はmemoryだけに持つ。
 */
class PendingPurchaseRegistry {

    record Key(UUID buyer, String requestId) {
    }

    record Operation(String productId, CompletableFuture<PurchaseResultCode> result) {
    }

    /** {@link #admit} の結果。 */
    sealed interface Admission permits Existing, Conflict, Busy, Started {
    }

    /** 既知の操作。resultは保存した結果のcopyで、呼び出し側が変えても記録は変わらない。 */
    record Existing(CompletableFuture<PurchaseResultCode> result) implements Admission {
    }

    /** 同じrequestIdが別の商品で使われた。 */
    record Conflict() implements Admission {
    }

    /** 別の購入が処理中。 */
    record Busy() implements Admission {
    }

    /** 新しい操作を処理中として登録した。呼び出し側がserviceを呼び、{@link #complete} で完了させる。 */
    record Started(Key key, Operation operation) implements Admission {
    }

    private final int maxCompletedPerPlayer;
    private final int maxCompletedTotal;

    // 以下のmapは lock の中でだけ触る
    private final Object lock = new Object();
    /** 処理中の操作。playerごとに1件。 */
    private final Map<UUID, Map.Entry<String, Operation>> pending = new HashMap<>();
    /** 完了した操作。完了した順に並ぶ。 */
    private final LinkedHashMap<Key, Operation> completed = new LinkedHashMap<>();

    PendingPurchaseRegistry(int maxCompletedPerPlayer, int maxCompletedTotal) {
        this.maxCompletedPerPlayer = maxCompletedPerPlayer;
        this.maxCompletedTotal = maxCompletedTotal;
    }

    Admission admit(UUID buyer, String requestId, String productId) {
        synchronized (this.lock) {
            Map.Entry<String, Operation> running = this.pending.get(buyer);
            Operation known = running != null && running.getKey().equals(requestId)
                    ? running.getValue()
                    : this.completed.get(new Key(buyer, requestId));

            if (known != null) {
                return known.productId().equals(productId)
                        ? new Existing(known.result().copy())
                        : new Conflict();
            }

            if (running != null) {
                return new Busy();
            }

            Operation operation = new Operation(productId, new CompletableFuture<>());
            this.pending.put(buyer, Map.entry(requestId, operation));
            return new Started(new Key(buyer, requestId), operation);
        }
    }

    /** 処理中の操作を完了にして結果を通知する。通知は lock の外で行う。 */
    void complete(Key key, Operation operation, PurchaseResultCode result) {
        synchronized (this.lock) {
            this.pending.remove(key.buyer());
            this.completed.put(key, operation);
            this.evict(key.buyer());
        }

        operation.result().complete(result);
    }

    /** 上限を超えた完了記録を古いものから消す。 */
    private void evict(UUID buyer) {
        long count = this.completed.keySet().stream().filter(key -> key.buyer().equals(buyer)).count();
        Iterator<Key> oldest = this.completed.keySet().iterator();

        while (count > this.maxCompletedPerPlayer) {
            if (oldest.next().buyer().equals(buyer)) {
                oldest.remove();
                count--;
            }
        }

        Iterator<Key> all = this.completed.keySet().iterator();
        while (this.completed.size() > this.maxCompletedTotal) {
            all.next();
            all.remove();
        }
    }
}
