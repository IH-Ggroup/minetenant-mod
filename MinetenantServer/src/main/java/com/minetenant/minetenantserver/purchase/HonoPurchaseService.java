package com.minetenant.minetenantserver.purchase;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import com.minetenant.minetenantserver.catalog.ProductDetailRequestProcessor;
import com.minetenant.minetenantserver.http.HonoApiClient;
import com.minetenant.minetenantserver.network.PurchaseResult;
import com.minetenant.minetenantserver.network.PurchaseResultCode;

/**
 * Honoの `POST /api/v1/minecraft/purchases` で購入を確定する。
 * 購入者はheaderのUUIDからHonoが決める。同じrequestIdの再送はHono側で同じ取引になる。
 * 結果不明の照会や自動再送はここでは行わない。
 */
public class HonoPurchaseService implements PurchaseService {

    static final String PURCHASES_PATH = "/api/v1/minecraft/purchases";
    static final String PLAYER_UUID_HEADER = "X-MineTenant-Player-UUID";

    private final HonoApiClient client;

    public HonoPurchaseService(HonoApiClient client) {
        this.client = client;
    }

    @Override
    public CompletableFuture<PurchaseResult> purchase(UUID buyer, String requestId, String productId) {
        // bodyに入る値なので、呼び出し元が検証済みでもここで再確認する
        if (buyer == null || requestId == null || !ProductDetailRequestProcessor.isValidProductId(productId)) {
            return CompletableFuture.completedFuture(PurchaseResult.of(PurchaseResultCode.INVALID_REQUEST));
        }

        return this.client.post(PURCHASES_PATH, requestId, new PurchaseApiRequest(productId, requestId),
                        Map.of(PLAYER_UUID_HEADER, buyer.toString()), PurchaseApiResult.class)
                .thenApply(outcome -> PurchaseResultMapper.from(outcome, requestId, productId));
    }
}
