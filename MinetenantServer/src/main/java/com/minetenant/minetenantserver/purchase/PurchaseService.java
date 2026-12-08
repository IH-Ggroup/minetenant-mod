package com.minetenant.minetenantserver.purchase;

import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import com.minetenant.minetenantserver.network.PurchaseResult;
import com.minetenant.minetenantserver.network.PurchaseResultCode;

/** 購入を実行するservice。 */
@FunctionalInterface
public interface PurchaseService {

    CompletableFuture<PurchaseResult> purchase(UUID buyer, String requestId, String productId);
}
