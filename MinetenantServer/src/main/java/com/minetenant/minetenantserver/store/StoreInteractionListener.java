package com.minetenant.minetenantserver.store;

import java.util.function.BiConsumer;

import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Hand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;

/** blockの右クリックをServer側で受け、登録済みの店舗markerだけを通知する。 */
public final class StoreInteractionListener {

    private StoreInteractionListener() {
    }

    public static void register(StoreInteractionHandler handler,
            BiConsumer<ServerPlayerEntity, StoreInteractionResult> onStore) {
        UseBlockCallback.EVENT.register((player, world, hand, hitResult) -> {
            // 両手で2回通知しないよう、main handだけを見る
            if (!(player instanceof ServerPlayerEntity serverPlayer)
                    || hand != Hand.MAIN_HAND || serverPlayer.isSpectator()) {
                return ActionResult.PASS;
            }

            String dimension = world.getRegistryKey().getValue().toString();
            BlockPos pos = hitResult.getBlockPos();
            Vec3d eye = serverPlayer.getEyePos();

            return handler.interact(
                    new MarkerPosition(dimension, pos.getX(), pos.getY(), pos.getZ()),
                    new PlayerLocation(dimension, eye.x, eye.y, eye.z))
                    .map(result -> {
                        onStore.accept(serverPlayer, result);
                        // 看板の編集や手持ちblockの設置でworldが変わらないよう、ここで止める
                        return (ActionResult) ActionResult.SUCCESS;
                    })
                    .orElse(ActionResult.PASS);
        });
    }
}
