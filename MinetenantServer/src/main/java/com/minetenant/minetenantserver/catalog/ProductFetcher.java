package com.minetenant.minetenantserver.catalog;

import java.util.List;
import java.util.concurrent.CompletableFuture;

import com.minetenant.minetenantserver.http.ApiResult;

/** 店舗の商品一覧の取得元。失敗は例外ではなく結果型で返す。 */
public interface ProductFetcher {

    CompletableFuture<ApiResult<List<ProductSummary>>> fetch(String storeId);
}
