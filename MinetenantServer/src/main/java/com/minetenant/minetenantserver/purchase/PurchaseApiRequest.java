package com.minetenant.minetenantserver.purchase;

/**
 * Honoの購入APIへ送る本文。契約で許される項目はこの2つだけ。
 * buyer・価格・sellerなどは含めない(購入者はheaderのUUIDからHonoが決める)。
 */
record PurchaseApiRequest(String productId, String requestId) {
}
