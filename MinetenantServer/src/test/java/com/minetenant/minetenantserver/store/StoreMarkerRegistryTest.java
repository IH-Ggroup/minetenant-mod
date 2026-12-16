package com.minetenant.minetenantserver.store;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** dimensionとblock位置の組で店舗markerを引けることを確認する。 */
class StoreMarkerRegistryTest {

    private static final String OVERWORLD = "minecraft:overworld";
    private static final StorePlot PLOT = new StorePlot(OVERWORLD, 0, 60, 0, 15, 70, 15);
    private static final MarkerPosition SIGN = new MarkerPosition(OVERWORLD, 2, 64, 3);

    private final StoreMarkerRegistry registry = new StoreMarkerRegistry();

    @Test
    void 登録した位置からstoreIdが引ける() {
        this.registry.register(new StoreMarker("store-a", SIGN, PLOT));

        assertEquals("store-a", this.registry.find(SIGN).orElseThrow().storeId());
    }

    @Test
    void 未登録の位置や別dimensionの同じ座標は引けない() {
        this.registry.register(new StoreMarker("store-a", SIGN, PLOT));

        assertTrue(this.registry.find(new MarkerPosition(OVERWORLD, 2, 65, 3)).isEmpty());
        assertTrue(this.registry.find(new MarkerPosition("minecraft:the_nether", 2, 64, 3)).isEmpty());
    }

    @Test
    void 同じ位置は上書きできない() {
        this.registry.register(new StoreMarker("store-a", SIGN, PLOT));

        assertThrows(IllegalStateException.class,
                () -> this.registry.register(new StoreMarker("store-b", SIGN, PLOT)));
        assertEquals("store-a", this.registry.find(SIGN).orElseThrow().storeId());
    }

    @Test
    void 区画の外のmarkerは作れない() {
        assertThrows(IllegalArgumentException.class,
                () -> new StoreMarker("store-a", new MarkerPosition(OVERWORLD, 16, 64, 3), PLOT));
    }

    @Test
    void 形式が不正なstoreIdは作れない() {
        assertThrows(IllegalArgumentException.class, () -> new StoreMarker("../a", SIGN, PLOT));
    }

    @Test
    void 登録済みのstoreIdかどうかを確認できる() {
        this.registry.register(new StoreMarker("store-a", SIGN, PLOT));

        assertTrue(this.registry.isRegisteredStore("store-a"));
        assertFalse(this.registry.isRegisteredStore("store-b"));
        assertFalse(this.registry.isRegisteredStore(null));
    }
}
