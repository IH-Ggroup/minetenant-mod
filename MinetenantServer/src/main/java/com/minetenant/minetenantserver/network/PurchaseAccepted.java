package com.minetenant.minetenantserver.network;

import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.codec.PacketCodecs;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.util.Identifier;

/**
 * 購入要求の結果を返すパケット(Server→Client)。クライアントとサーバーで同じ定義を持つ。
 * requestId は request の値をそのまま返す。
 */
public record PurchaseAccepted(String requestId, PurchaseResultCode code, String transactionId)
        implements CustomPayload {

    public static final CustomPayload.Id<PurchaseAccepted> ID =
            new CustomPayload.Id<>(Identifier.of("minetenant", "purchase_accepted"));
    public static final PacketCodec<RegistryByteBuf, PurchaseAccepted> CODEC = PacketCodec.tuple(
            PacketCodecs.string(PurchaseRequest.MAX_REQUEST_ID_LENGTH), PurchaseAccepted::requestId,
            PacketCodecs.VAR_INT.xmap(PurchaseResultCode::fromId, PurchaseResultCode::id), PurchaseAccepted::code,
            PacketCodecs.string(PurchaseResult.MAX_TRANSACTION_ID_LENGTH), PurchaseAccepted::transactionId,
            PurchaseAccepted::new);

    @Override
    public CustomPayload.Id<? extends CustomPayload> getId() {
        return ID;
    }
}
