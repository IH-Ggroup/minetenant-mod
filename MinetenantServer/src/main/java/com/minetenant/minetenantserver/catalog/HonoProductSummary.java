package com.minetenant.minetenantserver.catalog;

/** Honoの店舗別一覧のitem(Backend契約のMinecraftProductSummary)を受ける内部用の型。 */
record HonoProductSummary(String id, String storeId, String name, Long price, String status) {
}
