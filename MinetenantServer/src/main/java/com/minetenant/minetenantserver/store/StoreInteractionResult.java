package com.minetenant.minetenantserver.store;

/** 右クリックで特定できた店舗。storeIdはServerの登録情報から取る。 */
public record StoreInteractionResult(String storeId) {
}
