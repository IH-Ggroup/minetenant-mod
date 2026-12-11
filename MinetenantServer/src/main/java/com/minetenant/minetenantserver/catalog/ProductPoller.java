package com.minetenant.minetenantserver.catalog;

import java.util.Iterator;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.minetenant.minetenantserver.http.ApiError;
import com.minetenant.minetenantserver.http.ApiResult;

/**
 * 商品状態を1回分pollしてProductCacheを更新する。
 * 全体で実行中フラグを1つ持ち、前回が未完了なら次の呼び出しは何もしない。店舗は順番に1件ずつ取得する。
 * 成功した店舗だけcacheを入れ替える。店舗が404ならその店舗を消し、それ以外の失敗は前回値を残す。
 */
public final class ProductPoller implements AutoCloseable {

    private static final Logger LOGGER = LoggerFactory.getLogger("minetenantserver");

    private final ProductFetcher fetcher;
    private final ProductCache cache;
    private final Supplier<Set<String>> stores;
    private final AtomicBoolean running = new AtomicBoolean();
    /** close/reopenのたびに増やす。古いpollの遅れた結果でcacheを更新しないために使う。 */
    private volatile int epoch;
    private volatile boolean closed;

    public ProductPoller(ProductFetcher fetcher, ProductCache cache, Supplier<Set<String>> stores) {
        this.fetcher = fetcher;
        this.cache = cache;
        this.stores = stores;
    }

    public boolean isRunning() {
        return this.running.get();
    }

    /** 非ブロッキング。実行中・close後は何もしない。 */
    public void pollOnce() {
        // epochはCASより先に読む。close()が間に入っても、古いepochのまま動いて結果を捨てられる
        int myEpoch = this.epoch;
        if (this.closed || !this.running.compareAndSet(false, true)) {
            return;
        }
        try {
            List<String> ids = List.copyOf(this.stores.get());
            this.cache.retainStores(Set.copyOf(ids));
            pollNext(ids.iterator(), myEpoch);
        } catch (RuntimeException e) {
            LOGGER.warn("Product poll failed to start: {}", e.getClass().getSimpleName());
            finish(myEpoch);
        }
    }

    private void pollNext(Iterator<String> ids, int myEpoch) {
        if (this.epoch != myEpoch) {
            return;
        }
        if (!ids.hasNext()) {
            finish(myEpoch);
            return;
        }

        String storeId = ids.next();
        CompletableFuture<ApiResult<List<ProductSummary>>> future;
        try {
            future = this.fetcher.fetch(storeId);
        } catch (RuntimeException e) {
            LOGGER.warn("Product fetch threw: store={}, type={}", storeId, e.getClass().getSimpleName());
            pollNext(ids, myEpoch);
            return;
        }

        future.whenComplete((result, error) -> {
            if (this.epoch != myEpoch) {
                return;
            }
            try {
                if (error != null) {
                    LOGGER.warn("Product fetch failed: store={}, type={}", storeId, error.getClass().getSimpleName());
                } else {
                    apply(storeId, result);
                }
            } catch (RuntimeException e) {
                LOGGER.warn("Product poll apply failed: store={}, type={}", storeId, e.getClass().getSimpleName());
            }
            pollNext(ids, myEpoch);
        });
    }

    private void apply(String storeId, ApiResult<List<ProductSummary>> result) {
        if (result instanceof ApiResult.Success<List<ProductSummary>> success) {
            // 前回から変わったときだけinfoで出す(2.5秒ごとに出さない)
            boolean changed = !this.cache.get(storeId).map(success.data()::equals).orElse(false);
            this.cache.put(storeId, success.data());
            if (changed) {
                long available = success.data().stream().filter(p -> p.status() == ProductStatus.AVAILABLE).count();
                LOGGER.info("Product cache changed: store={}, total={}, available={}, sold={}", storeId,
                        success.data().size(), available, success.data().size() - available);
            }
            return;
        }

        ApiError error = ((ApiResult.Failure<List<ProductSummary>>) result).error();
        switch (error.kind()) {
            case NOT_FOUND -> {
                // 店舗が無いのは一時的な失敗ではなく確定した結果なので、cacheも消す
                this.cache.remove(storeId);
                LOGGER.warn("Product poll store not found: store={}", storeId);
            }
            case UNAUTHORIZED, FORBIDDEN, AUTH_UNAVAILABLE ->
                LOGGER.error("Product poll authentication failed: store={}, kind={}", storeId, error.kind());
            default -> LOGGER.warn("Product poll failed, keeping last value: store={}, kind={}", storeId, error.kind());
        }
    }

    private void finish(int myEpoch) {
        if (this.epoch == myEpoch) {
            this.running.set(false);
        }
    }

    /** 以降のpollを止める。実行中のpollの結果ではcacheを更新しない。 */
    @Override
    public void close() {
        this.closed = true;
        this.epoch++;
        this.running.set(false);
    }

    /** close後に再開できるようにする(Server再開用)。 */
    public void reopen() {
        this.epoch++;
        this.closed = false;
    }
}
