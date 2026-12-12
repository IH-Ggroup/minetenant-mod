package com.minetenant.minetenantserver.purchase;

import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import com.minetenant.minetenantserver.network.PurchaseResultCode;

/** 結果不明の購入を、Honoへ読み取り専用で照会する。新しい取引は作らない。 */
@FunctionalInterface
interface PurchaseLookup {

    /** 照会の結果。 */
    sealed interface Result permits Settled, Pending {
    }

    /** 結果が確定した。codeで終わらせ、これ以上は照会も再送もしない。 */
    record Settled(PurchaseResultCode code) implements Result {
    }

    /** まだ分からない。取引が見つからない場合も、POSTがcommit前かもしれないため「取引なし」とは断定しない。 */
    record Pending() implements Result {
    }

    CompletableFuture<Result> lookup(UUID buyer, String requestId, String productId);
}
