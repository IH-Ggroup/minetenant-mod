package com.minetenant.minetenantserver.growth;

import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Predicate;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.minetenant.minetenantserver.catalog.CatalogRequestProcessor;

/**
 * Clientから届いた成長値の要求を検証して StoreGrowthService に渡す。Minecraftのクラスには依存しない。
 * 状態を持たないので、同時に呼ばれてもリクエストごとの結果が混ざらない。
 * 不正な入力や例外でも落とさず、必ず結果を返す。
 */
public class StoreGrowthRequestProcessor {

    private static final Logger LOGGER = LoggerFactory.getLogger("minetenantserver");

    private final StoreGrowthService service;
    private final Predicate<String> isRegisteredStore;

    /**
     * @param isRegisteredStore Serverに登録済みのstoreIdか。Clientの申告だけで任意の店舗を引かせないために使う
     */
    public StoreGrowthRequestProcessor(StoreGrowthService service, Predicate<String> isRegisteredStore) {
        this.service = service;
        this.isRegisteredStore = isRegisteredStore;
    }

    /**
     * @param playerUuid Serverが接続中のplayerから取得したUUID
     * @param storeId    Clientから届いた店舗ID
     */
    public CompletableFuture<StoreGrowthApiResult> process(UUID playerUuid, String storeId) {
        if (playerUuid == null || !CatalogRequestProcessor.isValidStoreId(storeId) || !isRegistered(storeId)) {
            return CompletableFuture.completedFuture(
                    StoreGrowthApiResult.failure(StoreGrowthApiResult.Code.INVALID_REQUEST));
        }

        try {
            CompletableFuture<StoreGrowthApiResult> future = this.service.fetchGrowth(storeId);
            if (future == null) {
                return CompletableFuture.completedFuture(unknown());
            }

            return future.handle((result, error) -> {
                if (error != null) {
                    LOGGER.error("Store growth service failed", error);
                    return unknown();
                }

                return result == null ? unknown() : result;
            });
        } catch (RuntimeException e) {
            LOGGER.error("Store growth service failed", e);
            return CompletableFuture.completedFuture(unknown());
        }
    }

    private boolean isRegistered(String storeId) {
        try {
            return this.isRegisteredStore.test(storeId);
        } catch (RuntimeException e) {
            LOGGER.error("Store registry check failed", e);
            return false;
        }
    }

    private static StoreGrowthApiResult unknown() {
        return StoreGrowthApiResult.failure(StoreGrowthApiResult.Code.UNKNOWN);
    }
}
