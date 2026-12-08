package com.minetenant.minetenantclient.network;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import io.netty.buffer.Unpooled;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.registry.DynamicRegistryManager;

import org.junit.jupiter.api.Test;

/** 購入packetの往復、通信上の並び、文字数の上限を確認する。Client/Serverで同じ内容にする。 */
class PurchasePacketCodecTest {

    private static final String REQUEST_ID = "123e4567-e89b-42d3-a456-426614174000";

    private static RegistryByteBuf buffer() {
        return new RegistryByteBuf(Unpooled.buffer(), DynamicRegistryManager.EMPTY);
    }

    private static byte[] bytes(RegistryByteBuf buf) {
        byte[] result = new byte[buf.readableBytes()];
        buf.readBytes(result);
        return result;
    }

    @Test
    void requestRoundTrips() {
        RegistryByteBuf buf = buffer();
        PurchaseRequest.CODEC.encode(buf, new PurchaseRequest(REQUEST_ID, "product-1"));

        assertEquals(new PurchaseRequest(REQUEST_ID, "product-1"), PurchaseRequest.CODEC.decode(buf));
    }

    @Test
    void acceptedRoundTrips() {
        RegistryByteBuf buf = buffer();
        PurchaseAccepted.CODEC.encode(buf, new PurchaseAccepted(REQUEST_ID, PurchaseResultCode.BUSY, ""));

        assertEquals(new PurchaseAccepted(REQUEST_ID, PurchaseResultCode.BUSY, ""), PurchaseAccepted.CODEC.decode(buf));
    }

    @Test
    void encodedBytesMatchTheWireFormat() {
        RegistryByteBuf request = buffer();
        PurchaseRequest.CODEC.encode(request, new PurchaseRequest(REQUEST_ID, "product-1"));
        RegistryByteBuf expectedRequest = buffer();
        expectedRequest.writeString(REQUEST_ID);
        expectedRequest.writeString("product-1");

        RegistryByteBuf accepted = buffer();
        PurchaseAccepted.CODEC.encode(accepted, new PurchaseAccepted(REQUEST_ID, PurchaseResultCode.UNKNOWN, "tx-1"));
        RegistryByteBuf expectedAccepted = buffer();
        expectedAccepted.writeString(REQUEST_ID);
        expectedAccepted.writeVarInt(4);
        expectedAccepted.writeString("tx-1");

        assertArrayEquals(bytes(expectedRequest), bytes(request));
        assertArrayEquals(bytes(expectedAccepted), bytes(accepted));
    }

    @Test
    void overlongStringsAreRejected() {
        assertThrows(RuntimeException.class, () -> PurchaseRequest.CODEC.encode(buffer(),
                new PurchaseRequest("a".repeat(37), "product-1")));
        assertThrows(RuntimeException.class, () -> PurchaseRequest.CODEC.encode(buffer(),
                new PurchaseRequest(REQUEST_ID, "a".repeat(65))));
    }
}
