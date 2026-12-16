package com.minetenant.minetenantserver.network;

import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.codec.PacketCodecs;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.util.Identifier;

import com.minetenant.minetenantserver.growth.StoreGrowthApiResult;
import com.minetenant.minetenantserver.growth.StoreGrowthSnapshot;

/**
 * 店舗の成長値を返すパケット(Server→Client)。クライアントとサーバーで同じ定義を持つ。
 * 表示に必要な値だけを持つ(storeId・owner・tokenは含めない)。値はHonoの確定値で、Clientは再計算しない。
 * 失敗時は値がすべて0・falseになるので、表示側は必ず code を先に見ること。
 */
public record StoreGrowthResponse(long requestId, StoreGrowthResultCode code, int level, long points,
        long nextLevelPoints, int levelProgressPercent, int maxLevel, boolean isMaxLevel) implements CustomPayload {

    public static final CustomPayload.Id<StoreGrowthResponse> ID =
            new CustomPayload.Id<>(Identifier.of("minetenant", "store_growth_response"));

    public static final PacketCodec<RegistryByteBuf, StoreGrowthResponse> CODEC = PacketCodec.tuple(
            PacketCodecs.VAR_LONG, StoreGrowthResponse::requestId,
            PacketCodecs.VAR_INT.xmap(StoreGrowthResultCode::fromId, StoreGrowthResultCode::id),
            StoreGrowthResponse::code,
            PacketCodecs.VAR_INT, StoreGrowthResponse::level,
            PacketCodecs.VAR_LONG, StoreGrowthResponse::points,
            PacketCodecs.VAR_LONG, StoreGrowthResponse::nextLevelPoints,
            PacketCodecs.VAR_INT, StoreGrowthResponse::levelProgressPercent,
            PacketCodecs.VAR_INT, StoreGrowthResponse::maxLevel,
            PacketCodecs.BOOLEAN, StoreGrowthResponse::isMaxLevel,
            StoreGrowthResponse::new);

    public static StoreGrowthResponse of(long requestId, StoreGrowthApiResult result) {
        StoreGrowthResultCode code = StoreGrowthResultCode.from(result.code());
        StoreGrowthSnapshot s = result.snapshot();
        if (s == null) {
            return new StoreGrowthResponse(requestId, code, 0, 0, 0, 0, 0, false);
        }

        return new StoreGrowthResponse(requestId, code, s.level(), s.points(), s.nextLevelPoints(),
                s.levelProgressPercent(), s.maxLevel(), s.isMaxLevel());
    }

    @Override
    public CustomPayload.Id<? extends CustomPayload> getId() {
        return ID;
    }
}
