package com.minetenant.minetenantserver.network;

import java.util.function.Predicate;

import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.server.network.ServerPlayerEntity;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.minetenant.minetenantserver.growth.StoreGrowthRequestProcessor;
import com.minetenant.minetenantserver.growth.StoreGrowthService;

/**
 * 店舗成長のpacketを受け取り、結果を送信者だけに返す。
 * UUIDは context.player() から取るので、Clientは偽のUUIDを申告できない。
 */
public final class StoreGrowthPacketHandler {

    private static final Logger LOGGER = LoggerFactory.getLogger("minetenantserver");

    private StoreGrowthPacketHandler() {
    }

    public static void register(StoreGrowthService service, Predicate<String> isRegisteredStore) {
        StoreGrowthRequestProcessor processor = new StoreGrowthRequestProcessor(service, isRegisteredStore);

        ServerPlayNetworking.registerGlobalReceiver(StoreGrowthRequest.ID, (payload, context) -> {
            ServerPlayerEntity player = context.player();
            long requestId = payload.requestId();

            // 取得はHTTP通信で非同期なのでtickを止めない。完了後の送信はserver threadで行い、その間に切断したplayerには送らない
            processor.process(player.getUuid(), payload.storeId()).thenAccept(result ->
                    context.server().execute(() -> {
                        LOGGER.info("Store growth request handled: player={}, result={}",
                                player.getName().getString(), result.code());
                        if (player.networkHandler != null && player.networkHandler.isConnectionOpen()) {
                            ServerPlayNetworking.send(player, StoreGrowthResponse.of(requestId, result));
                        }
                    }));
        });
    }
}
