package com.minetenant.minetenantserver.catalog;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

class ProductCacheTest {

    private static ProductSummary product(String id, ProductStatus status) {
        return new ProductSummary(id, "store-a", "Name", 100, status);
    }

    @Test
    void putThenGet() {
        ProductCache cache = new ProductCache();
        cache.put("store-a", List.of(product("p1", ProductStatus.AVAILABLE)));

        assertEquals(List.of(product("p1", ProductStatus.AVAILABLE)), cache.get("store-a").orElseThrow());
    }

    @Test
    void getUnknownStoreIsEmpty() {
        assertTrue(new ProductCache().get("store-a").isEmpty());
    }

    @Test
    void putReplacesWholeList() {
        ProductCache cache = new ProductCache();
        cache.put("store-a", List.of(product("p1", ProductStatus.AVAILABLE), product("p2", ProductStatus.AVAILABLE)));
        cache.put("store-a", List.of(product("p1", ProductStatus.SOLD)));

        assertEquals(List.of(product("p1", ProductStatus.SOLD)), cache.get("store-a").orElseThrow());
    }

    @Test
    void returnedListIsImmutable() {
        ProductCache cache = new ProductCache();
        cache.put("store-a", List.of(product("p1", ProductStatus.AVAILABLE)));

        List<ProductSummary> list = cache.get("store-a").orElseThrow();
        assertThrows(UnsupportedOperationException.class, () -> list.add(product("p2", ProductStatus.SOLD)));
    }

    @Test
    void putCopiesInput() {
        ProductCache cache = new ProductCache();
        List<ProductSummary> input = new ArrayList<>(List.of(product("p1", ProductStatus.AVAILABLE)));
        cache.put("store-a", input);
        input.clear();

        assertEquals(1, cache.get("store-a").orElseThrow().size());
    }

    @Test
    void removeAndRetainStores() {
        ProductCache cache = new ProductCache();
        cache.put("store-a", List.of());
        cache.put("store-b", List.of());
        cache.put("store-c", List.of());

        cache.remove("store-a");
        cache.retainStores(Set.of("store-b"));

        assertTrue(cache.get("store-a").isEmpty());
        assertTrue(cache.get("store-b").isPresent());
        assertTrue(cache.get("store-c").isEmpty());
    }
}
