package com.minetenant.minetenantserver.purchase;

import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import com.minetenant.minetenantserver.network.PurchaseResultCode;

/** Honoにつながるまでの仮実装。常に受け付ける。 */
public class FixturePurchaseService implements PurchaseService {

    @Override
    public CompletableFuture<PurchaseResultCode> purchase(UUID buyer, String requestId, String productId) {
        return CompletableFuture.completedFuture(PurchaseResultCode.ACCEPTED);
    }
}
