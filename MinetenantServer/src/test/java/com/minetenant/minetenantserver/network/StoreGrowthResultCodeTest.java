package com.minetenant.minetenantserver.network;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

import com.minetenant.minetenantserver.growth.StoreGrowthApiResult;

/** ClientとServerで数値を揃えるため、通信上の数値を固定して確認する。 */
class StoreGrowthResultCodeTest {

    @Test
    void idsAreFixed() {
        assertEquals(0, StoreGrowthResultCode.SUCCESS.id());
        assertEquals(1, StoreGrowthResultCode.INVALID_REQUEST.id());
        assertEquals(2, StoreGrowthResultCode.UNAUTHORIZED.id());
        assertEquals(3, StoreGrowthResultCode.STORE_NOT_FOUND.id());
        assertEquals(4, StoreGrowthResultCode.SERVER_ERROR.id());
        assertEquals(5, StoreGrowthResultCode.TIMEOUT.id());
        assertEquals(6, StoreGrowthResultCode.UNKNOWN.id());
    }

    @Test
    void unknownIdBecomesUnknown() {
        assertEquals(StoreGrowthResultCode.UNKNOWN, StoreGrowthResultCode.fromId(-1));
        assertEquals(StoreGrowthResultCode.UNKNOWN, StoreGrowthResultCode.fromId(999));
    }

    @Test
    void すべてのApiResultのcodeを同名の通信codeへ変換できる() {
        for (StoreGrowthApiResult.Code code : StoreGrowthApiResult.Code.values()) {
            assertEquals(code.name(), StoreGrowthResultCode.from(code).name());
        }
    }
}
