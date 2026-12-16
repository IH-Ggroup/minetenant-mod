package com.minetenant.minetenantserver.growth;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.minetenant.minetenantserver.http.ApiError;
import com.minetenant.minetenantserver.http.ApiResult;

/** Honoの呼び出し結果を StoreGrowthApiResult に変換する。Hono実装の StoreGrowthService から使う。 */
final class StoreGrowthResultMapper {

    private static final Logger LOGGER = LoggerFactory.getLogger("minetenantserver");

    private StoreGrowthResultMapper() {
    }

    /** 要求したstoreId以外の値や契約外の値は、別店舗の値を表示しないよう UNKNOWN にする。 */
    static StoreGrowthApiResult fromHono(String storeId, ApiResult<HonoStoreGrowth> result) {
        if (result instanceof ApiResult.Failure<HonoStoreGrowth> failure) {
            return StoreGrowthApiResult.failure(codeOf(failure.error()));
        }

        HonoStoreGrowth data = ((ApiResult.Success<HonoStoreGrowth>) result).data();
        StoreGrowthSnapshot snapshot = toSnapshot(storeId, data);
        if (snapshot == null) {
            LOGGER.warn("Hono growth response does not match the contract");
            return StoreGrowthApiResult.failure(StoreGrowthApiResult.Code.UNKNOWN);
        }

        return StoreGrowthApiResult.success(snapshot);
    }

    private static StoreGrowthSnapshot toSnapshot(String storeId, HonoStoreGrowth data) {
        if (data == null || !storeId.equals(data.storeId()) || data.level() == null || data.points() == null
                || data.nextLevelPoints() == null || data.levelProgressPercent() == null
                || data.maxLevel() == null || data.isMaxLevel() == null) {
            return null;
        }

        try {
            return new StoreGrowthSnapshot(data.storeId(), data.level(), data.points(), data.nextLevelPoints(),
                    data.levelProgressPercent(), data.maxLevel(), data.isMaxLevel());
        } catch (RuntimeException e) {
            return null;
        }
    }

    static StoreGrowthApiResult.Code codeOf(ApiError error) {
        return switch (error.kind()) {
            case UNAUTHORIZED, FORBIDDEN, AUTH_UNAVAILABLE -> StoreGrowthApiResult.Code.UNAUTHORIZED;
            case NOT_FOUND -> StoreGrowthApiResult.Code.STORE_NOT_FOUND;
            case SERVER_ERROR -> StoreGrowthApiResult.Code.SERVER_ERROR;
            case TIMEOUT -> StoreGrowthApiResult.Code.TIMEOUT;
            default -> StoreGrowthApiResult.Code.UNKNOWN;
        };
    }
}
