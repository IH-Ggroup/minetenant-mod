package com.minetenant.minetenantserver.store;

import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/** block位置から店舗markerを引く、Server側の登録表。看板の文字は見ない。 */
public class StoreMarkerRegistry {

    private final Map<MarkerPosition, StoreMarker> markers = new ConcurrentHashMap<>();

    /** @throws IllegalStateException 同じ位置が登録済みの場合 */
    public void register(StoreMarker marker) {
        if (this.markers.putIfAbsent(marker.position(), marker) != null) {
            throw new IllegalStateException("Marker already registered at " + marker.position());
        }
    }

    public Optional<StoreMarker> find(MarkerPosition position) {
        return Optional.ofNullable(this.markers.get(position));
    }
}
