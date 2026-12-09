package com.minetenant.minetenantserver.catalog;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;

import org.junit.jupiter.api.Test;

import com.minetenant.minetenantserver.http.ApiError;
import com.minetenant.minetenantserver.http.ApiResult;

class ProductPollerTest {

    /** 呼び出しを記録し、手動で完了させるfake。 */
    static final class FakeFetcher implements ProductFetcher {
        final List<String> calls = new ArrayList<>();
        final Map<String, CompletableFuture<ApiResult<List<ProductSummary>>>> pending = new LinkedHashMap<>();
        RuntimeException toThrow;

        @Override
        public CompletableFuture<ApiResult<List<ProductSummary>>> fetch(String storeId) {
            calls.add(storeId);
            if (toThrow != null) {
                throw toThrow;
            }
            CompletableFuture<ApiResult<List<ProductSummary>>> f = new CompletableFuture<>();
            pending.put(storeId, f);
            return f;
        }

        void complete(String storeId, List<ProductSummary> products) {
            pending.remove(storeId).complete(new ApiResult.Success<>(products));
        }

        void fail(String storeId, ApiError.Kind kind) {
            pending.remove(storeId).complete(new ApiResult.Failure<>(ApiError.of(kind)));
        }
    }

    private final FakeFetcher fetcher = new FakeFetcher();
    private final ProductCache cache = new ProductCache();
    private Set<String> stores = new java.util.LinkedHashSet<>(List.of("store-a"));
    private final Supplier<Set<String>> supplier = () -> stores;
    private final ProductPoller poller = new ProductPoller(fetcher, cache, supplier);

    private static ProductSummary product(String store, ProductStatus status) {
        return new ProductSummary("p1", store, "Name", 100, status);
    }

    @Test
    void updatesCacheAndReflectsAvailableToSold() {
        poller.pollOnce();
        fetcher.complete("store-a", List.of(product("store-a", ProductStatus.AVAILABLE)));
        assertEquals(ProductStatus.AVAILABLE, cache.get("store-a").orElseThrow().get(0).status());

        poller.pollOnce();
        fetcher.complete("store-a", List.of(product("store-a", ProductStatus.SOLD)));
        assertEquals(ProductStatus.SOLD, cache.get("store-a").orElseThrow().get(0).status());
        assertFalse(poller.isRunning());
    }

    @Test
    void pollsStoresSequentially() {
        stores = new java.util.LinkedHashSet<>(List.of("store-a", "store-b"));

        poller.pollOnce();
        assertEquals(List.of("store-a"), fetcher.calls);

        fetcher.complete("store-a", List.of());
        assertEquals(List.of("store-a", "store-b"), fetcher.calls);
        fetcher.complete("store-b", List.of());
        assertFalse(poller.isRunning());
    }

    @Test
    void skipsWhileRunningAndResumesAfterCompletion() {
        poller.pollOnce();
        poller.pollOnce();
        poller.pollOnce();
        assertEquals(1, fetcher.calls.size());
        assertTrue(poller.isRunning());

        fetcher.complete("store-a", List.of());
        poller.pollOnce();
        assertEquals(2, fetcher.calls.size());
    }

    @Test
    void failureKeepsLastGoodValue() {
        for (ApiError.Kind kind : List.of(ApiError.Kind.SERVER_ERROR, ApiError.Kind.TIMEOUT,
                ApiError.Kind.UNAUTHORIZED, ApiError.Kind.INVALID_JSON)) {
            poller.pollOnce();
            fetcher.complete("store-a", List.of(product("store-a", ProductStatus.AVAILABLE)));

            poller.pollOnce();
            fetcher.fail("store-a", kind);

            assertEquals(List.of(product("store-a", ProductStatus.AVAILABLE)), cache.get("store-a").orElseThrow(),
                    kind.name());
            assertFalse(poller.isRunning());
        }
    }

    @Test
    void notFoundRemovesStore() {
        poller.pollOnce();
        fetcher.complete("store-a", List.of(product("store-a", ProductStatus.AVAILABLE)));

        poller.pollOnce();
        fetcher.fail("store-a", ApiError.Kind.NOT_FOUND);

        assertTrue(cache.get("store-a").isEmpty());
    }

    @Test
    void oneStoreFailureDoesNotBlockOthers() {
        stores = new java.util.LinkedHashSet<>(List.of("store-a", "store-b"));

        poller.pollOnce();
        fetcher.fail("store-a", ApiError.Kind.TIMEOUT);
        fetcher.complete("store-b", List.of(product("store-b", ProductStatus.SOLD)));

        assertTrue(cache.get("store-a").isEmpty());
        assertEquals(1, cache.get("store-b").orElseThrow().size());
    }

    @Test
    void emptyStoresClearsCacheAndFetchesNothing() {
        cache.put("store-a", List.of());
        stores = Set.of();

        poller.pollOnce();

        assertTrue(fetcher.calls.isEmpty());
        assertTrue(cache.get("store-a").isEmpty());
        assertFalse(poller.isRunning());
    }

    @Test
    void removedStoreIsRemovedFromCache() {
        stores = new java.util.LinkedHashSet<>(List.of("store-a", "store-b"));
        poller.pollOnce();
        fetcher.complete("store-a", List.of());
        fetcher.complete("store-b", List.of());

        stores = new java.util.LinkedHashSet<>(List.of("store-a"));
        poller.pollOnce();
        fetcher.complete("store-a", List.of());

        assertTrue(cache.get("store-b").isEmpty());
        assertTrue(cache.get("store-a").isPresent());
    }

    @Test
    void fetcherThrowingDoesNotStickRunningFlag() {
        fetcher.toThrow = new IllegalStateException("boom");
        poller.pollOnce();
        assertFalse(poller.isRunning());

        fetcher.toThrow = null;
        poller.pollOnce();
        assertEquals(List.of("store-a", "store-a"), fetcher.calls);
    }

    @Test
    void supplierThrowingDoesNotStickRunningFlag() {
        ProductPoller bad = new ProductPoller(fetcher, cache, () -> {
            throw new IllegalStateException("boom");
        });

        bad.pollOnce();

        assertFalse(bad.isRunning());
    }

    @Test
    void closeWhileRunningDoesNotUpdateCache() {
        poller.pollOnce();
        poller.close();
        fetcher.complete("store-a", List.of(product("store-a", ProductStatus.AVAILABLE)));

        assertTrue(cache.get("store-a").isEmpty());
        assertFalse(poller.isRunning());

        poller.pollOnce();
        assertEquals(1, fetcher.calls.size());
    }

    @Test
    void reopenAllowsPollingAgain() {
        poller.close();
        poller.reopen();

        poller.pollOnce();

        assertEquals(1, fetcher.calls.size());
    }
}
