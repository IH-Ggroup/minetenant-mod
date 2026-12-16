package com.minetenant.minetenantserver.store;

import java.util.Objects;

/** world内のblock位置。dimensionは "minecraft:overworld" の形式。 */
public record MarkerPosition(String dimension, int x, int y, int z) {

    public MarkerPosition {
        Objects.requireNonNull(dimension, "dimension");
    }
}
