package com.minetenant.minetenantserver.network;

import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.codec.PacketCodecs;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.util.Identifier;

/**
 * 店舗の成長値を要求するパケット(Client→Server)。クライアントとサーバーで同じ定義を持つ。
 * UUIDなどの本人情報は含めない。Serverが接続中のplayerから取得する。
 */
public record StoreGrowthRequest(long requestId, String storeId) implements CustomPayload {

    /** storeIdの最大文字数。これを超えるpacketは復号時に拒否される。 */
    public static final int MAX_STORE_ID_LENGTH = 64;

    public static final CustomPayload.Id<StoreGrowthRequest> ID =
            new CustomPayload.Id<>(Identifier.of("minetenant", "store_growth_request"));
    public static final PacketCodec<RegistryByteBuf, StoreGrowthRequest> CODEC = PacketCodec.tuple(
            PacketCodecs.VAR_LONG, StoreGrowthRequest::requestId,
            PacketCodecs.string(MAX_STORE_ID_LENGTH), StoreGrowthRequest::storeId,
            StoreGrowthRequest::new);

    @Override
    public CustomPayload.Id<? extends CustomPayload> getId() {
        return ID;
    }
}
