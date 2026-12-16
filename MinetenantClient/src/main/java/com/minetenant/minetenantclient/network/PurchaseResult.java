package com.minetenant.minetenantclient.network;

/**
 * 購入要求の結果。取引IDは購入が成立したときだけ持ち、それ以外は空文字。
 * ClientとServerで同じ定義を持つ。
 */
public record PurchaseResult(PurchaseResultCode code, String transactionId) {

    public static final int MAX_TRANSACTION_ID_LENGTH = 64;

    public PurchaseResult {
        // packetの上限を超えるIDは、結果そのものが届かなくならないように捨てる
        if (code != PurchaseResultCode.ACCEPTED || transactionId == null
                || transactionId.length() > MAX_TRANSACTION_ID_LENGTH) {
            transactionId = "";
        }
    }

    public static PurchaseResult of(PurchaseResultCode code) {
        return new PurchaseResult(code, "");
    }
}
