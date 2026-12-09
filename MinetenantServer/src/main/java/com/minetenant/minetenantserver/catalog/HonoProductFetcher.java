package com.minetenant.minetenantserver.catalog;

import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.regex.Pattern;

import com.google.gson.reflect.TypeToken;
import com.minetenant.minetenantserver.http.ApiError;
import com.minetenant.minetenantserver.http.ApiResult;
import com.minetenant.minetenantserver.http.HonoApiClient;

/**
 * Honoの `GET /api/v1/minecraft/stores/{storeId}/products` で店舗の商品一覧を取得する。
 * Server認証(Bearer)はHonoApiClientがpathを見て付ける。
 */
public class HonoProductFetcher implements ProductFetcher {

    static final String STORES_PATH = "/api/v1/minecraft/stores/";
    private static final Pattern STORE_ID = Pattern.compile("[A-Za-z0-9_-]{1,64}");
    private static final Type LIST_TYPE = TypeToken.getParameterized(List.class, HonoProductSummary.class).getType();

    private final HonoApiClient client;

    public HonoProductFetcher(HonoApiClient client) {
        this.client = client;
    }

    static boolean isValidStoreId(String storeId) {
        return storeId != null && STORE_ID.matcher(storeId).matches();
    }

    @Override
    public CompletableFuture<ApiResult<List<ProductSummary>>> fetch(String storeId) {
        // pathに入る値なので、呼び出し元が検証済みでもここで再確認する
        if (!isValidStoreId(storeId)) {
            return CompletableFuture.completedFuture(new ApiResult.Failure<>(ApiError.of(ApiError.Kind.INVALID_REQUEST)));
        }

        return this.client.<List<HonoProductSummary>>get(STORES_PATH + storeId + "/products", LIST_TYPE)
                .thenApply(result -> convert(storeId, result));
    }

    private static ApiResult<List<ProductSummary>> convert(String storeId, ApiResult<List<HonoProductSummary>> result) {
        if (result instanceof ApiResult.Failure<List<HonoProductSummary>> failure) {
            return new ApiResult.Failure<>(failure.error());
        }

        try {
            List<HonoProductSummary> items = ((ApiResult.Success<List<HonoProductSummary>>) result).data();
            List<ProductSummary> products = new ArrayList<>();
            for (HonoProductSummary item : items) {
                if (!storeId.equals(item.storeId())) {
                    // 別店舗の商品が混ざった応答は、取得した店舗のcacheに入れない
                    return new ApiResult.Failure<>(ApiError.of(ApiError.Kind.INVALID_JSON));
                }
                products.add(new ProductSummary(item.id(), item.storeId(), item.name(), item.price(),
                        "available".equals(item.status()) ? ProductStatus.AVAILABLE : ProductStatus.SOLD));
            }
            return new ApiResult.Success<>(products);
        } catch (RuntimeException e) {
            // 項目が欠けている・不正な場合は、一部だけ使わず応答全体を不正とする
            return new ApiResult.Failure<>(ApiError.of(ApiError.Kind.INVALID_JSON));
        }
    }
}
