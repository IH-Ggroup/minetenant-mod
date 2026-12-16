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

import com.minetenant.minetenantserver.network.PurchaseResult;
import com.minetenant.minetenantserver.network.PurchaseResultCode;

/**
 * 購入操作(player UUID + requestId)の処理中・完了の記録を持つ。
 * 重複の判定と上限の管理だけを行い、serviceの呼び出しは行わない。複数のthreadから呼んでよい。
 * 記録はmemoryだけに持つ。
 * <ul>
 * <li>確定した結果は、完了から保存期間を過ぎるか、件数の上限を超えたら古いものから消す。</li>
 * <li>結果不明(UNKNOWN)の記録は、Honoの保持期間が決まるまで消さない(時間でも件数でも)。消すと同じrequestIdが新規扱いになり、
 * 確認し直しの回数が戻って、Honoの保持期間が切れたあとに二重購入になりうるため。上限に達したら、新しい購入を受け付けない。</li>
 * <li>結果不明の記録は、同じrequestId・productIdの再要求に限り、1回だけ確認し直せる。</li>
 * <li>未解決の操作(処理中と結果不明)は {@link PendingPurchaseStore} に保存する。再起動で失われた処理中の操作は、結果不明として読み込む。</li>
 * </ul>
 */
class PendingPurchaseRegistry {

    record Key(UUID buyer, String requestId) {
    }

    /** rechecked: 結果不明のあとの確認し直しとして始めた操作。確認し直しは1回までなので、再度の確認し直しはしない。 */
    record Operation(String productId, CompletableFuture<PurchaseResult> result, boolean rechecked,
            long createdAtMillis) {
    }

    private record Done(Operation operation, PurchaseResult result, long completedNanos) {
    }

    /** {@link #admit} の結果。 */
    sealed interface Admission permits Existing, Conflict, Busy, Rejected, Started {
    }

    /** 既知の操作。resultは保存した結果のcopyで、呼び出し側が変えても記録は変わらない。 */
    record Existing(CompletableFuture<PurchaseResult> result) implements Admission {
    }

    /** 同じrequestIdが別の商品で使われた。 */
    record Conflict() implements Admission {
    }

    /** 別の購入が処理中。 */
    record Busy() implements Admission {
    }

    /** 結果不明の操作が上限まで溜まっていて、新しい購入を受け付けない。既にある操作の確認し直しは受け付ける。 */
    record Rejected() implements Admission {
    }

    /** 新しい操作を処理中として登録した。呼び出し側がserviceを呼び、{@link #complete} で完了させる。 */
    record Started(Key key, Operation operation) implements Admission {
    }

    private final int maxConfirmedPerPlayer;
    private final int maxConfirmedTotal;
    private final int maxUnresolvedPerPlayer;
    private final int maxUnresolvedTotal;
    private final long retentionNanos;
    private final LongSupplier nanoClock;

    // 以下のmapは lock の中でだけ触る
    private final Object lock = new Object();
    /** 処理中の操作。playerごとに1件。 */
    private final Map<UUID, Map.Entry<String, Operation>> pending = new HashMap<>();
    /** 完了した操作。完了した順に並ぶ。 */
    private final LinkedHashMap<Key, Done> completed = new LinkedHashMap<>();
    private PendingPurchaseStore store = PendingPurchaseStore.NONE;

    /**
     * @param maxConfirmedPerPlayer  確定済みの記録を残す件数(playerごと)。超えたら古いものから消す
     * @param maxConfirmedTotal      確定済みの記録を残す件数(全体)
     * @param maxUnresolvedPerPlayer 結果不明・処理中の操作の件数(playerごと)。達したら新しい購入を受け付けない
     * @param maxUnresolvedTotal     結果不明・処理中の操作の件数(全体)
     */
    PendingPurchaseRegistry(int maxConfirmedPerPlayer, int maxConfirmedTotal, int maxUnresolvedPerPlayer,
            int maxUnresolvedTotal, Duration retention, LongSupplier nanoClock) {
        this.maxConfirmedPerPlayer = maxConfirmedPerPlayer;
        this.maxConfirmedTotal = maxConfirmedTotal;
        this.maxUnresolvedPerPlayer = maxUnresolvedPerPlayer;
        this.maxUnresolvedTotal = maxUnresolvedTotal;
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
                        CompletableFuture.completedFuture(PurchaseResult.of(PurchaseResultCode.UNKNOWN)), entry.rechecked(),
                        entry.createdAtMillis());
                this.completed.put(new Key(entry.buyer(), entry.requestId()),
                        new Done(operation, PurchaseResult.of(PurchaseResultCode.UNKNOWN), now));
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
                boolean recheckable = done.result().code() == PurchaseResultCode.UNKNOWN && !done.operation().rechecked();
                if (!recheckable) {
                    return new Existing(done.operation().result().copy());
                }
            }

            if (running != null) {
                return new Busy();
            }

            // 既にある結果不明の操作の確認し直しは、枠を増やさないので上限に関係なく受け付ける
            if (done == null && this.tooManyUnresolved(buyer)) {
                return new Rejected();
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

    /** 結果不明と処理中の操作が、playerごと・全体の上限に達しているか。lockの中で呼ぶ。 */
    private boolean tooManyUnresolved(UUID buyer) {
        long perPlayer = this.pending.containsKey(buyer) ? 1 : 0;
        long total = this.pending.size();
        for (Map.Entry<Key, Done> entry : this.completed.entrySet()) {
            if (entry.getValue().result().code() == PurchaseResultCode.UNKNOWN) {
                total++;
                if (entry.getKey().buyer().equals(buyer)) {
                    perPlayer++;
                }
            }
        }
        return perPlayer >= this.maxUnresolvedPerPlayer || total >= this.maxUnresolvedTotal;
    }

    private Admission share(Operation operation, String productId) {
        // 呼び出し側が保存した結果を書き換えられないよう、copyを返す
        return operation.productId().equals(productId)
                ? new Existing(operation.result().copy())
                : new Conflict();
    }

    /** 処理中の操作を完了にして結果を通知する。通知は lock の外で行う。 */
    void complete(Key key, Operation operation, PurchaseResult result) {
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
            if (done.result().code() == PurchaseResultCode.UNKNOWN) {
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
        this.completed.values().removeIf(done -> done.result().code() != PurchaseResultCode.UNKNOWN
                && now - done.completedNanos() >= this.retentionNanos);
    }

    /** 上限を超えた確定済みの記録を古いものから消す。結果不明の記録は消さない。 */
    private void evict(UUID buyer) {
        long perPlayer = this.completed.entrySet().stream()
                .filter(entry -> isConfirmed(entry.getValue()) && entry.getKey().buyer().equals(buyer)).count();
        long total = this.completed.values().stream().filter(PendingPurchaseRegistry::isConfirmed).count();

        Iterator<Map.Entry<Key, Done>> oldest = this.completed.entrySet().iterator();
        while (oldest.hasNext() && (perPlayer > this.maxConfirmedPerPlayer || total > this.maxConfirmedTotal)) {
            Map.Entry<Key, Done> entry = oldest.next();
            if (!isConfirmed(entry.getValue())) {
                continue;
            }

            boolean samePlayer = entry.getKey().buyer().equals(buyer);
            // playerごとの上限を超えている間は、そのplayerの古い記録だけを消す
            if (perPlayer > this.maxConfirmedPerPlayer && !samePlayer && total <= this.maxConfirmedTotal) {
                continue;
            }

            oldest.remove();
            total--;
            if (samePlayer) {
                perPlayer--;
            }
        }
    }

    private static boolean isConfirmed(Done done) {
        return done.result().code() != PurchaseResultCode.UNKNOWN;
    }
}
