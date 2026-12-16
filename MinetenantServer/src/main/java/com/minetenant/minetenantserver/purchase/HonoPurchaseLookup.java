package com.minetenant.minetenantserver.purchase;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.minetenant.minetenantserver.http.ApiError;
import com.minetenant.minetenantserver.http.ApiResult;
import com.minetenant.minetenantserver.http.HonoApiClient;
import com.minetenant.minetenantserver.network.PurchaseResult;
import com.minetenant.minetenantserver.network.PurchaseResultCode;

/**
 * Honoの `GET /api/v1/minecraft/purchases/requests/{requestId}` で購入結果を照会する。
 * 照会は読み取り専用で、商品・取引・pointsを更新しない。
 */
class HonoPurchaseLookup implements PurchaseLookup {

    private static final Logger LOGGER = LoggerFactory.getLogger("minetenantserver");

    static final String LOOKUP_PATH = "/api/v1/minecraft/purchases/requests/";

    private final HonoApiClient client;

    HonoPurchaseLookup(HonoApiClient client) {
        this.client = client;
    }

    @Override
    public CompletableFuture<Result> lookup(UUID buyer, String requestId, String productId) {
        String path = LOOKUP_PATH + URLEncoder.encode(requestId, StandardCharsets.UTF_8);
        return this.client.get(path, Map.of(HonoPurchaseService.PLAYER_UUID_HEADER, buyer.toString()),
                        PurchaseApiResult.class)
                .thenApply(result -> toResult(result, requestId, productId));
    }

    private static Result toResult(ApiResult<PurchaseApiResult> result, String requestId, String productId) {
        return switch (result) {
            case ApiResult.Success<PurchaseApiResult> success -> {
                if (success.data().matches(requestId, productId)) {
                    yield new Settled(new PurchaseResult(PurchaseResultCode.ACCEPTED, success.data().id()));
                }
                // 別の購入を指す応答は採用しない
                LOGGER.warn("Hono purchase lookup response does not match the request");
                yield new Pending();
            }
            case ApiResult.Failure<PurchaseApiResult> failure -> switch (failure.error().kind()) {
                // 認証の失敗は、待っても直らないので確定させる
                case UNAUTHORIZED, FORBIDDEN, AUTH_UNAVAILABLE -> new Settled(PurchaseResult.of(PurchaseResultCode.AUTH_FAILED));
                // 404(commit前の可能性)・5xx・timeout・切断などは、まだ分からない
                default -> new Pending();
            };
        };
    }
}
