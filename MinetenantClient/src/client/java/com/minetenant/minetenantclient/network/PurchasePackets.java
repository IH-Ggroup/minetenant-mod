package com.minetenant.minetenantclient.network;

import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.MinecraftClient;

import fi.dy.masa.malilib.util.StringUtils;

import com.minetenant.minetenantclient.debug.DebugLog;
import com.minetenant.minetenantclient.purchase.JsonUnresolvedPurchaseStore;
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
    }, new JsonUnresolvedPurchaseStore(
            FabricLoader.getInstance().getConfigDir().resolve("minetenantclient").resolve("pending-purchases.json")));

    private PurchasePackets() {
    }

    /**
     * 接続したときに呼ぶ。結果不明のまま残っている購入があれば、同じrequestIdで確認し直す。
     * 保存は接続先Serverとplayer UUIDごとに分ける。
     */
    public static void onJoin(MinecraftClient client) {
        String server = client.getCurrentServerEntry() != null ? client.getCurrentServerEntry().address : "singleplayer";
        java.util.UUID player = client.getSession().getUuidOrNull();
        if (player == null) {
            return;
        }

        CLIENT.onJoin(server + "|" + player);
    }

    /** 結果packetの受信を登録する。 */
    public static void register() {
        // 再接続時の確認し直しの結果。結果画面ができるまではdebug logに出す
        CLIENT.setRecoveryListener((productId, code) -> DebugLog.add(DebugLog.Level.INFO,
                String.format(StringUtils.translate("minetenantclient.debug.log.purchase_result"), code)));
        ClientPlayNetworking.registerGlobalReceiver(PurchaseAccepted.ID,
                (payload, context) -> CLIENT.onResponse(payload.requestId(),
                        new PurchaseResult(payload.code(), payload.transactionId())));
    }
}
