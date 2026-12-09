package com.minetenant.minetenantserver.store;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** 登録marker・区画・距離がすべて正しいときだけstoreIdが取れることを確認する。 */
class StoreInteractionHandlerTest {

    private static final String OVERWORLD = "minecraft:overworld";
    private static final String NETHER = "minecraft:the_nether";
    private static final StorePlot PLOT = new StorePlot(OVERWORLD, 0, 60, 0, 15, 70, 15);
    private static final MarkerPosition SIGN = new MarkerPosition(OVERWORLD, 2, 64, 3);

    private final StoreMarkerRegistry registry = new StoreMarkerRegistry();
    private final StoreInteractionHandler handler = new StoreInteractionHandler(this.registry);

    @BeforeEach
    void register() {
        this.registry.register(new StoreMarker("store-a", SIGN, PLOT));
    }

    private Optional<StoreInteractionResult> click(MarkerPosition block, String dimension,
            double x, double y, double z) {
        return this.handler.interact(block, new PlayerLocation(dimension, x, y, z));
    }

    @Test
    void 区画内で近くから登録markerを押すとstoreIdが取れる() {
        assertEquals(new StoreInteractionResult("store-a"),
                click(SIGN, OVERWORLD, 2.5, 64.5, 5.5).orElseThrow());
    }

    @Test
    void 未登録のblockは何も返さない() {
        assertTrue(click(new MarkerPosition(OVERWORLD, 3, 64, 3), OVERWORLD, 2.5, 64.5, 5.5).isEmpty());
    }

    @Test
    void 区画の外からは何も返さない() {
        // markerの近くだが、区画(z>=0)の外
        assertTrue(click(SIGN, OVERWORLD, 2.5, 64.5, -0.5).isEmpty());
    }

    @Test
    void 区画の端のblock内は区画内として扱う() {
        assertTrue(click(SIGN, OVERWORLD, 2.5, 64.5, 0.0).isPresent());
        assertTrue(click(SIGN, OVERWORLD, -0.1, 64.5, 3.5).isEmpty());
    }

    @Test
    void 別dimensionのplayerには何も返さない() {
        assertTrue(click(SIGN, NETHER, 2.5, 64.5, 5.5).isEmpty());
    }

    @Test
    void 遠すぎると何も返さない() {
        // block中心(2.5, 64.5, 3.5)から6block
        assertTrue(click(SIGN, OVERWORLD, 2.5, 64.5, 9.5).isEmpty());
    }

    @Test
    void 上限ちょうどの距離は許可する() {
        assertTrue(click(SIGN, OVERWORLD, 2.5, 64.5, 3.5 + StoreInteractionHandler.MAX_DISTANCE).isPresent());
    }
}
