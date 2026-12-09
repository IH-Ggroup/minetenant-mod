package com.minetenant.minetenantserver.store;

import java.util.Optional;

/**
 * 右クリックされたblockとplayerの位置から、開いてよい店舗を判定する。
 * Minecraftのクラスには依存せず、worldも変更しない。
 */
public class StoreInteractionHandler {

    /** playerの目からblockの中心までの上限。 */
    public static final double MAX_DISTANCE = 5.0;

    private final StoreMarkerRegistry registry;

    public StoreInteractionHandler(StoreMarkerRegistry registry) {
        this.registry = registry;
    }

    public Optional<StoreInteractionResult> interact(MarkerPosition block, PlayerLocation player) {
        return this.registry.find(block)
                .filter(marker -> isInPlot(marker.plot(), player))
                .filter(marker -> isNear(marker.position(), player))
                .map(marker -> new StoreInteractionResult(marker.storeId()));
    }

    private static boolean isInPlot(StorePlot plot, PlayerLocation player) {
        return plot.contains(new MarkerPosition(player.dimension(),
                (int) Math.floor(player.x()), (int) Math.floor(player.y()), (int) Math.floor(player.z())));
    }

    private static boolean isNear(MarkerPosition block, PlayerLocation player) {
        double dx = player.x() - (block.x() + 0.5);
        double dy = player.y() - (block.y() + 0.5);
        double dz = player.z() - (block.z() + 0.5);
        return dx * dx + dy * dy + dz * dz <= MAX_DISTANCE * MAX_DISTANCE;
    }
}
