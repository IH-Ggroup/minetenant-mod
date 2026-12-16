package com.minetenant.minetenantserver.network;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.netty.buffer.Unpooled;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.registry.DynamicRegistryManager;

import org.junit.jupiter.api.Test;

import com.minetenant.minetenantserver.growth.StoreGrowthApiResult;
import com.minetenant.minetenantserver.growth.StoreGrowthSnapshot;

/** 成長値のpacketが対称に符号化でき、Clientへ表示値だけが渡ることを確認する。 */
class StoreGrowthPacketCodecTest {

    private static RegistryByteBuf buffer() {
        return new RegistryByteBuf(Unpooled.buffer(), DynamicRegistryManager.EMPTY);
    }

    private static StoreGrowthResponse roundTrip(StoreGrowthResponse response) {
        RegistryByteBuf buf = buffer();
        StoreGrowthResponse.CODEC.encode(buf, response);
        return StoreGrowthResponse.CODEC.decode(buf);
    }

    @Test
    void requestRoundTrips() {
        RegistryByteBuf buf = buffer();
        StoreGrowthRequest.CODEC.encode(buf, new StoreGrowthRequest(42L, "store-a"));

        assertEquals(new StoreGrowthRequest(42L, "store-a"), StoreGrowthRequest.CODEC.decode(buf));
    }

    @Test
    void 成功responseは表示値だけを往復できる() {
        StoreGrowthSnapshot snapshot = new StoreGrowthSnapshot("store-a", 2, 150, 150, 16, 5, false);

        StoreGrowthResponse decoded = roundTrip(StoreGrowthResponse.of(7L, StoreGrowthApiResult.success(snapshot)));

        assertEquals(7L, decoded.requestId());
        assertEquals(StoreGrowthResultCode.SUCCESS, decoded.code());
        assertEquals(2, decoded.level());
        assertEquals(150, decoded.points());
        assertEquals(150, decoded.nextLevelPoints());
        assertEquals(16, decoded.levelProgressPercent());
        assertEquals(5, decoded.maxLevel());
        assertFalse(decoded.isMaxLevel());
    }

    @Test
    void 最大levelの値を往復できる() {
        StoreGrowthSnapshot snapshot = new StoreGrowthSnapshot("store-a", 5, 1001, 0, 100, 5, true);

        StoreGrowthResponse decoded = roundTrip(StoreGrowthResponse.of(1L, StoreGrowthApiResult.success(snapshot)));

        assertEquals(5, decoded.level());
        assertEquals(0, decoded.nextLevelPoints());
        assertTrue(decoded.isMaxLevel());
    }

    @Test
    void 失敗responseは値が全て0で理由だけを持つ() {
        StoreGrowthResponse decoded = roundTrip(StoreGrowthResponse.of(8L,
                StoreGrowthApiResult.failure(StoreGrowthApiResult.Code.STORE_NOT_FOUND)));

        assertEquals(StoreGrowthResultCode.STORE_NOT_FOUND, decoded.code());
        assertEquals(0, decoded.level());
        assertEquals(0, decoded.points());
        assertEquals(0, decoded.nextLevelPoints());
        assertEquals(0, decoded.levelProgressPercent());
        assertEquals(0, decoded.maxLevel());
        assertFalse(decoded.isMaxLevel());
    }

    @Test
    void responseにstoreIdなどsnapshot以外の識別情報を持たない() {
        // 表示に必要な値だけ: requestId, code, 成長値6つ。storeIdは要求側が既に知っているので返さない
        assertEquals(8, StoreGrowthResponse.class.getRecordComponents().length);
    }
}
