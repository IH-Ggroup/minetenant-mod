package com.minetenant.minetenantserver.network;

import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.server.network.ServerPlayerEntity;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.minetenant.minetenantserver.purchase.PurchaseRequestController;
import com.minetenant.minetenantserver.purchase.PurchaseService;

/**
 * 購入要求のpacketを受け取り、結果を送信者だけに返す。
 * UUIDは context.player() から取るので、Clientは偽のUUIDを申告できない。
 */
public final class PurchasePacketHandler {

    private static final Logger LOGGER = LoggerFactory.getLogger("minetenantserver");

    private PurchasePacketHandler() {
    }

    public static void register(PurchaseService service) {
        PurchaseRequestController controller = new PurchaseRequestController(service);

        ServerPlayNetworking.registerGlobalReceiver(PurchaseRequest.ID, (payload, context) -> {
            ServerPlayerEntity player = context.player();
            String requestId = payload.requestId();

            // 完了後の送信はserver threadで行い、その間に切断したplayerには送らない
            controller.process(player.getUuid(), requestId, payload.productId()).thenAccept(code ->
                    context.server().execute(() -> {
                        LOGGER.info("Purchase request handled: player={}, result={}",
                                player.getName().getString(), code);
                        if (player.networkHandler != null && player.networkHandler.isConnectionOpen()) {
                            ServerPlayNetworking.send(player, new PurchaseAccepted(requestId, code));
                        }
                    }));
        });
    }
}
