package com.minetenant.minetenantserver.store;

import java.util.Objects;

/** 店舗の区画。min/maxのblockも区画に含む。 */
public record StorePlot(String dimension, int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {

    public StorePlot {
        Objects.requireNonNull(dimension, "dimension");
        if (minX > maxX || minY > maxY || minZ > maxZ) {
            throw new IllegalArgumentException("Plot min must not exceed max");
        }
    }

    public boolean contains(MarkerPosition position) {
        return this.dimension.equals(position.dimension())
                && position.x() >= this.minX && position.x() <= this.maxX
                && position.y() >= this.minY && position.y() <= this.maxY
                && position.z() >= this.minZ && position.z() <= this.maxZ;
    }
}
