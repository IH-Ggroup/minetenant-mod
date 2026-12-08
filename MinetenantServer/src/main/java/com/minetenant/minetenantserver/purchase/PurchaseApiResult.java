package com.minetenant.minetenantserver.purchase;

import java.util.Set;

/**
 * Honoの購入API(MinecraftPurchase)の応答。使わない項目は読み捨てる。
 * 欠落した項目はnullになるため、契約に合うかは {@link #matches} で確認する。
 */
record PurchaseApiResult(String id, String requestId, String productId, Long amount, String status,
        String createdAt) {

    private static final Set<String> STATUSES = Set.of("paid", "shipping", "complete");

    /** 必須項目がそろい、送った要求と同じ購入を指しているか。 */
    boolean matches(String expectedRequestId, String expectedProductId) {
        return id != null && !id.isBlank()
                && expectedRequestId.equals(requestId)
                && expectedProductId.equals(productId)
                && amount != null
                && status != null && STATUSES.contains(status);
    }
}
