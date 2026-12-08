package com.minetenant.minetenantserver.catalog;

import java.lang.reflect.Type;
import java.util.List;
import java.util.concurrent.CompletableFuture;

import com.google.gson.reflect.TypeToken;
import com.minetenant.minetenantserver.http.HonoApiClient;
import com.minetenant.minetenantserver.network.CatalogResultCode;

/**
 * Honoの `GET /api/v1/minecraft/stores/{storeId}/products` で店舗の商品一覧を取得する。毎回取得し、キャッシュしない。
 * Server認証(Bearer)はHonoApiClientがpathを見て付ける。tokenはここでは扱わない。
 * 契約: minetenant-backend の docs/api.md「店舗別商品一覧」(develop f2402cf で確認)。
 * storeIdの登録確認は呼び出し側(CatalogRequestProcessor)が行う。
 */
public class HonoCatalogService implements CatalogService {

    static final String STORES_PATH = "/api/v1/minecraft/stores/";
    static final String PRODUCTS_SUFFIX = "/products";
    private static final Type LIST_TYPE = new TypeToken<List<HonoProductSummary>>() { }.getType();

    private final HonoApiClient client;

    public HonoCatalogService(HonoApiClient client) {
        this.client = client;
    }

    @Override
    public CompletableFuture<CatalogResult> fetchProducts(String storeId) {
        // pathに入る値なので、呼び出し元が検証済みでもここで再確認する
        if (!CatalogRequestProcessor.isValidStoreId(storeId)) {
            return CompletableFuture.completedFuture(CatalogResult.failure(CatalogResultCode.INVALID_REQUEST));
        }

        return this.client.<List<HonoProductSummary>>get(STORES_PATH + storeId + PRODUCTS_SUFFIX, LIST_TYPE)
                .thenApply(result -> CatalogResultMapper.fromHono(storeId, result));
    }
}
