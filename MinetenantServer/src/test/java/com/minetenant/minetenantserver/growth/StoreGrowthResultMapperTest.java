package com.minetenant.minetenantserver.growth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import com.minetenant.minetenantserver.http.ApiError;
import com.minetenant.minetenantserver.http.ApiResult;
import com.minetenant.minetenantserver.http.JsonCodec;

/** Backend契約(api.md)の境界値表どおりに、Honoのgrowth応答をStoreGrowthApiResultへ変換できるか確認する。 */
class StoreGrowthResultMapperTest {

    private static final String STORE = "store-mine";

    private static StoreGrowthApiResult map(String json) {
        return StoreGrowthResultMapper.fromHono(STORE, JsonCodec.decode(json, HonoStoreGrowth.class));
    }

    private static String json(String storeId, Object level, Object points, Object next, Object percent,
            Object max, Object isMax) {
        return "{\"data\":{\"storeId\":" + quote(storeId) + ",\"level\":" + level + ",\"points\":" + points
                + ",\"nextLevelPoints\":" + next + ",\"levelProgressPercent\":" + percent
                + ",\"maxLevel\":" + max + ",\"isMaxLevel\":" + isMax + "}}";
    }

    private static String quote(String value) {
        return value == null ? "null" : "\"" + value + "\"";
    }

    @Test
    void level1の開始値を変換できる() {
        StoreGrowthApiResult result = map(json(STORE, 1, 0, 100, 0, 5, false));

        assertTrue(result.isSuccess());
        StoreGrowthSnapshot s = result.snapshot();
        assertEquals(STORE, s.storeId());
        assertEquals(1, s.level());
        assertEquals(0, s.points());
        assertEquals(100, s.nextLevelPoints());
        assertEquals(0, s.levelProgressPercent());
        assertEquals(5, s.maxLevel());
        assertFalse(s.isMaxLevel());
    }

    @Test
    void level1の最終値とlevel2の開始値を変換できる() {
        StoreGrowthSnapshot lv1 = map(json(STORE, 1, 99, 1, 99, 5, false)).snapshot();
        StoreGrowthSnapshot lv2 = map(json(STORE, 2, 100, 200, 0, 5, false)).snapshot();

        assertEquals(1, lv1.level());
        assertEquals(1, lv1.nextLevelPoints());
        assertEquals(2, lv2.level());
        assertEquals(200, lv2.nextLevelPoints());
    }

    @Test
    void 最大levelは次levelまでの値0と進捗100を変換できる() {
        StoreGrowthSnapshot s = map(json(STORE, 5, 1001, 0, 100, 5, true)).snapshot();

        assertEquals(5, s.level());
        assertEquals(1001, s.points());
        assertEquals(0, s.nextLevelPoints());
        assertEquals(100, s.levelProgressPercent());
        assertTrue(s.isMaxLevel());
    }

    @Test
    void 契約外の項目は読み捨てる() {
        String body = "{\"data\":{\"storeId\":\"store-mine\",\"level\":2,\"points\":150,\"nextLevelPoints\":150,"
                + "\"levelProgressPercent\":25,\"maxLevel\":5,\"isMaxLevel\":false,\"ownerId\":\"user-x\"}}";

        assertTrue(map(body).isSuccess());
    }

    @Test
    void 要求と違うstoreIdはUNKNOWNにする() {
        StoreGrowthApiResult result = map(json("store-other", 1, 0, 100, 0, 5, false));

        assertEquals(StoreGrowthApiResult.Code.UNKNOWN, result.code());
        assertNull(result.snapshot());
    }

    @Test
    void 必須項目が欠けているときはUNKNOWNにする() {
        // levelProgressPercentが無い
        String body = "{\"data\":{\"storeId\":\"store-mine\",\"level\":1,\"points\":0,\"nextLevelPoints\":100,"
                + "\"maxLevel\":5,\"isMaxLevel\":false}}";

        assertEquals(StoreGrowthApiResult.Code.UNKNOWN, map(body).code());
    }

    @Test
    void 範囲外の値や矛盾した値はUNKNOWNにする() {
        // level 0 / level > maxLevel / 負のpoints / 進捗101% / levelとisMaxLevelの不一致
        String[] bodies = {
            json(STORE, 0, 0, 100, 0, 5, false),
            json(STORE, 6, 0, 0, 100, 5, true),
            json(STORE, 1, -1, 100, 0, 5, false),
            json(STORE, 1, 0, 100, 101, 5, false),
            json(STORE, 3, 300, 300, 0, 5, true),
            json(STORE, 5, 1000, 0, 100, 5, false),
        };

        for (String body : bodies) {
            assertEquals(StoreGrowthApiResult.Code.UNKNOWN, map(body).code(), body);
        }
    }

    @Test
    void JSONが不正なときはUNKNOWNにする() {
        assertEquals(StoreGrowthApiResult.Code.UNKNOWN, map("not json").code());
    }

    @ParameterizedTest
    @EnumSource(ApiError.Kind.class)
    void API失敗は種類ごとの結果へ変換する(ApiError.Kind kind) {
        StoreGrowthApiResult result = StoreGrowthResultMapper.fromHono(STORE,
                new ApiResult.Failure<HonoStoreGrowth>(ApiError.of(kind)));

        StoreGrowthApiResult.Code expected = Map.ofEntries(
                Map.entry(ApiError.Kind.UNAUTHORIZED, StoreGrowthApiResult.Code.UNAUTHORIZED),
                Map.entry(ApiError.Kind.FORBIDDEN, StoreGrowthApiResult.Code.UNAUTHORIZED),
                Map.entry(ApiError.Kind.AUTH_UNAVAILABLE, StoreGrowthApiResult.Code.UNAUTHORIZED),
                Map.entry(ApiError.Kind.NOT_FOUND, StoreGrowthApiResult.Code.STORE_NOT_FOUND),
                Map.entry(ApiError.Kind.SERVER_ERROR, StoreGrowthApiResult.Code.SERVER_ERROR),
                Map.entry(ApiError.Kind.TIMEOUT, StoreGrowthApiResult.Code.TIMEOUT))
                .getOrDefault(kind, StoreGrowthApiResult.Code.UNKNOWN);

        assertEquals(expected, result.code());
        assertNull(result.snapshot());
    }
}
