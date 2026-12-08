package com.minetenant.minetenantserver.store;

import com.minetenant.minetenantserver.catalog.CatalogRequestProcessor;

/** 右クリック対象の看板・棚・カウンター1つ分の登録。 */
public record StoreMarker(String storeId, MarkerPosition position, StorePlot plot) {

    public StoreMarker {
        if (!CatalogRequestProcessor.isValidStoreId(storeId)) {
            throw new IllegalArgumentException("Invalid storeId");
        }
        if (!plot.contains(position)) {
            throw new IllegalArgumentException("Marker must be inside its plot");
        }
    }
}
