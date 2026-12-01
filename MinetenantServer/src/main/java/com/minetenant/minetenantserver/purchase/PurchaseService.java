package com.minetenant.minetenantserver.purchase;

import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import com.minetenant.minetenantserver.network.PurchaseResultCode;

/** 購入を実行するservice。今はfixtureだけで、Honoへの接続は #46 で追加する。 */
@FunctionalInterface
public interface PurchaseService {

    CompletableFuture<PurchaseResultCode> purchase(UUID buyer, String requestId, String productId);
}
