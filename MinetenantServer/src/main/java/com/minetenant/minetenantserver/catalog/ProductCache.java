package com.minetenant.minetenantserver.catalog;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * 店舗ごとの商品一覧のcache。店舗単位でimmutableなスナップショットを丸ごと入れ替える。
 * 読み手は常に一貫した一覧を見られる(書き込み中の中途半端な状態は見えない)。
 */
public final class ProductCache {

    private volatile Map<String, List<ProductSummary>> snapshot = Map.of();

    public synchronized void put(String storeId, List<ProductSummary> products) {
        Map<String, List<ProductSummary>> next = new HashMap<>(this.snapshot);
        next.put(storeId, List.copyOf(products));
        this.snapshot = Map.copyOf(next);
    }

    public synchronized void remove(String storeId) {
        Map<String, List<ProductSummary>> next = new HashMap<>(this.snapshot);
        next.remove(storeId);
        this.snapshot = Map.copyOf(next);
    }

    /** storeIdsに含まれない店舗を消す。 */
    public synchronized void retainStores(Set<String> storeIds) {
        Map<String, List<ProductSummary>> next = new HashMap<>(this.snapshot);
        next.keySet().retainAll(storeIds);
        this.snapshot = Map.copyOf(next);
    }

    public Optional<List<ProductSummary>> get(String storeId) {
        return Optional.ofNullable(this.snapshot.get(storeId));
    }
}
