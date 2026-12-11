package com.minetenant.minetenantserver.catalog;

/**
 * Honoの店舗別商品一覧JSON(Backend契約のMinecraftProductSummary)を受ける内部用の型。Clientへは渡さない。
 * 契約外の項目がJSONにあっても読み捨てる。
 */
record HonoProductSummary(String id, String storeId, String name, Long price, String status) {
}
