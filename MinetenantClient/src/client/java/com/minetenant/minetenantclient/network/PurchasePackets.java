package com.minetenant.minetenantclient.network;

import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;

import com.minetenant.minetenantclient.purchase.PurchasePacketClient;

/**
 * 購入packetの実送信と受信の登録。PurchasePacketClient を実際の通信につなぐ。
 */
public final class PurchasePackets {

    public static final PurchasePacketClient CLIENT = new PurchasePacketClient(new PurchasePacketClient.Transport() {
        @Override
        public boolean canSend() {
            return ClientPlayNetworking.canSend(PurchaseRequest.ID);
        }

        @Override
        public void send(String requestId, String productId) {
            ClientPlayNetworking.send(new PurchaseRequest(requestId, productId));
        }
    });

    private PurchasePackets() {
    }

    /** 結果packetの受信を登録する。 */
    public static void register() {
        ClientPlayNetworking.registerGlobalReceiver(PurchaseAccepted.ID,
                (payload, context) -> CLIENT.onResponse(payload.requestId(),
                        new PurchaseResult(payload.code(), payload.transactionId())));
    }
}
