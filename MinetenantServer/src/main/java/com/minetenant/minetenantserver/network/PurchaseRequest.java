package com.minetenant.minetenantserver.network;

import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.codec.PacketCodecs;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.util.Identifier;

/**
 * 購入を要求するパケット(Client→Server)。クライアントとサーバーで同じ定義を持つ。
 * 送るのはrequestIdとproductIdだけ。価格やUUIDなどの本人情報は含めない(Serverが取得する)。
 * requestIdは購入確定1回につき1つで、再送では同じ値を使う。
 */
public record PurchaseRequest(String requestId, String productId) implements CustomPayload {

    /** requestId(UUID)の文字数。 */
    public static final int MAX_REQUEST_ID_LENGTH = 36;

    /** productIdの最大文字数。 */
    public static final int MAX_PRODUCT_ID_LENGTH = 64;

    public static final CustomPayload.Id<PurchaseRequest> ID =
            new CustomPayload.Id<>(Identifier.of("minetenant", "purchase_request"));
    public static final PacketCodec<RegistryByteBuf, PurchaseRequest> CODEC = PacketCodec.tuple(
            PacketCodecs.string(MAX_REQUEST_ID_LENGTH), PurchaseRequest::requestId,
            PacketCodecs.string(MAX_PRODUCT_ID_LENGTH), PurchaseRequest::productId,
            PurchaseRequest::new);

    @Override
    public CustomPayload.Id<? extends CustomPayload> getId() {
        return ID;
    }
}
