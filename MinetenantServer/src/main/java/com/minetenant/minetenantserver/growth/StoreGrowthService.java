package com.minetenant.minetenantserver.growth;

import java.util.concurrent.CompletableFuture;

/**
 * 店舗の成長値の取得元。失敗は例外ではなく StoreGrowthApiResult の失敗で返し、Futureは例外完了しない。
 */
public interface StoreGrowthService {

    CompletableFuture<StoreGrowthApiResult> fetchGrowth(String storeId);
}
