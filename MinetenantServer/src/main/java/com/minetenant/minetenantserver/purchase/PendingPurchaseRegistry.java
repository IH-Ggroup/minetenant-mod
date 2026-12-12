package com.minetenant.minetenantserver.purchase;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.LongSupplier;

import com.minetenant.minetenantserver.network.PurchaseResultCode;

/**
 * 購入操作(player UUID + requestId)の処理中・完了の記録を持つ。
 * 重複の判定と上限の管理だけを行い、serviceの呼び出しは行わない。複数のthreadから呼んでよい。
 * 記録はmemoryだけに持つ。
 * <ul>
 * <li>確定した結果は、完了から保存期間を過ぎたら消す。</li>
 * <li>結果不明(UNKNOWN)の記録は、Honoの保持期間が決まるまで時間では消さない(件数の上限では消える)。</li>
 * <li>結果不明の記録は、同じrequestId・productIdの再要求に限り、1回だけ確認し直せる。</li>
 * <li>未解決の操作(処理中と結果不明)は {@link PendingPurchaseStore} に保存する。再起動で失われた処理中の操作は、結果不明として読み込む。</li>
 * </ul>
 */
class PendingPurchaseRegistry {

    record Key(UUID buyer, String requestId) {
    }

    /** rechecked: 結果不明のあとの確認し直しとして始めた操作。確認し直しは1回までなので、再度の確認し直しはしない。 */
    record Operation(String productId, CompletableFuture<PurchaseResultCode> result, boolean rechecked,
            long createdAtMillis) {
    }

    private record Done(Operation operation, PurchaseResultCode code, long completedNanos) {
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
    private final long retentionNanos;
    private final LongSupplier nanoClock;

    // 以下のmapは lock の中でだけ触る
    private final Object lock = new Object();
    /** 処理中の操作。playerごとに1件。 */
    private final Map<UUID, Map.Entry<String, Operation>> pending = new HashMap<>();
    /** 完了した操作。完了した順に並ぶ。 */
    private final LinkedHashMap<Key, Done> completed = new LinkedHashMap<>();
    private PendingPurchaseStore store = PendingPurchaseStore.NONE;

    PendingPurchaseRegistry(int maxCompletedPerPlayer, int maxCompletedTotal, Duration retention,
            LongSupplier nanoClock) {
        this.maxCompletedPerPlayer = maxCompletedPerPlayer;
        this.maxCompletedTotal = maxCompletedTotal;
        this.retentionNanos = retention.toNanos();
        this.nanoClock = nanoClock;
    }

    /**
     * 保存先をつなぎ、保存済みの未解決操作を結果不明として読み込む。起動時に、要求を受け付ける前に1回だけ呼ぶ。
     * 保存はlockの中で行う。ファイルは小さく、上限が決まっているため。
     */
    void attach(PendingPurchaseStore store) {
        List<PendingPurchaseStore.Entry> entries = store.load();
        synchronized (this.lock) {
            this.store = store;
            long now = this.nanoClock.getAsLong();
            for (PendingPurchaseStore.Entry entry : entries) {
                Operation operation = new Operation(entry.productId(),
                        CompletableFuture.completedFuture(PurchaseResultCode.UNKNOWN), entry.rechecked(),
                        entry.createdAtMillis());
                this.completed.put(new Key(entry.buyer(), entry.requestId()),
                        new Done(operation, PurchaseResultCode.UNKNOWN, now));
            }
            for (PendingPurchaseStore.Entry entry : entries) {
                this.evict(entry.buyer());
            }
        }
    }

    Admission admit(UUID buyer, String requestId, String productId) {
        synchronized (this.lock) {
            this.purgeExpired();

            Key key = new Key(buyer, requestId);
            Map.Entry<String, Operation> running = this.pending.get(buyer);

            if (running != null && running.getKey().equals(requestId)) {
                return this.share(running.getValue(), productId);
            }

            Done done = this.completed.get(key);
            if (done != null) {
                if (!done.operation().productId().equals(productId)) {
                    return new Conflict();
                }
                // 結果不明で、まだ確認し直していない記録だけ、1回確認し直せる
                boolean recheckable = done.code() == PurchaseResultCode.UNKNOWN && !done.operation().rechecked();
                if (!recheckable) {
                    return new Existing(done.operation().result().copy());
                }
            }

            if (running != null) {
                return new Busy();
            }

            if (done != null) {
                this.completed.remove(key);
            }
            // 確認し直しでも、作成時刻は最初の操作のままにする
            long createdAt = done != null ? done.operation().createdAtMillis() : System.currentTimeMillis();
            Operation operation = new Operation(productId, new CompletableFuture<>(), done != null, createdAt);
            this.pending.put(buyer, Map.entry(requestId, operation));
            this.persist();
            return new Started(key, operation);
        }
    }

    private Admission share(Operation operation, String productId) {
        // 呼び出し側が保存した結果を書き換えられないよう、copyを返す
        return operation.productId().equals(productId)
                ? new Existing(operation.result().copy())
                : new Conflict();
    }

    /** 処理中の操作を完了にして結果を通知する。通知は lock の外で行う。 */
    void complete(Key key, Operation operation, PurchaseResultCode result) {
        synchronized (this.lock) {
            this.pending.remove(key.buyer());
            this.completed.put(key, new Done(operation, result, this.nanoClock.getAsLong()));
            this.evict(key.buyer());
            this.persist();
        }

        operation.result().complete(result);
    }

    /** 未解決の操作(処理中と結果不明)を保存する。lockの中で呼ぶ。 */
    private void persist() {
        List<PendingPurchaseStore.Entry> entries = new ArrayList<>();
        this.pending.forEach((buyer, running) -> entries.add(entryOf(buyer, running.getKey(), running.getValue())));
        this.completed.forEach((key, done) -> {
            if (done.code() == PurchaseResultCode.UNKNOWN) {
                entries.add(entryOf(key.buyer(), key.requestId(), done.operation()));
            }
        });
        this.store.save(entries);
    }

    private static PendingPurchaseStore.Entry entryOf(UUID buyer, String requestId, Operation operation) {
        return new PendingPurchaseStore.Entry(buyer, requestId, operation.productId(), operation.rechecked(),
                operation.createdAtMillis());
    }

    /** 保存期間を過ぎた、確定済みの記録を消す。結果不明の記録は残す。 */
    private void purgeExpired() {
        long now = this.nanoClock.getAsLong();
        this.completed.values().removeIf(done -> done.code() != PurchaseResultCode.UNKNOWN
                && now - done.completedNanos() >= this.retentionNanos);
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
