package com.minetenant.minetenantserver.growth;

import java.util.concurrent.CompletableFuture;

import com.minetenant.minetenantserver.catalog.CatalogRequestProcessor;
import com.minetenant.minetenantserver.http.HonoApiClient;

/**
 * Honoの `GET /api/v1/stores/{storeId}/growth` で店舗の成長値を取得する。毎回取得し、キャッシュしない。
 * このpathは認証不要の公開GETで、Bearerは付かない(HonoApiClientはMinecraft routeにだけ付ける)。
 * level・次levelまでの値はHonoの確定値をそのまま使い、MODでは再計算しない。
 * 契約: minetenant-backend の docs/api.md「店舗」の growth。
 * 通信は非同期で、Server tickをブロックしない。結果でworldを触る場合は呼び出し側でServer threadへ戻すこと。
 */
public class HonoStoreGrowthService implements StoreGrowthService {

    static final String STORES_PATH = "/api/v1/stores/";
    static final String GROWTH_SUFFIX = "/growth";

    private final HonoApiClient client;

    public HonoStoreGrowthService(HonoApiClient client) {
        this.client = client;
    }

    @Override
    public CompletableFuture<StoreGrowthApiResult> fetchGrowth(String storeId) {
        // pathに入る値なので、ここで形式を確認してから組み立てる
        if (!CatalogRequestProcessor.isValidStoreId(storeId)) {
            return CompletableFuture.completedFuture(
                    StoreGrowthApiResult.failure(StoreGrowthApiResult.Code.INVALID_REQUEST));
        }

        return this.client.get(STORES_PATH + storeId + GROWTH_SUFFIX, HonoStoreGrowth.class)
                .thenApply(result -> StoreGrowthResultMapper.fromHono(storeId, result));
    }
}
