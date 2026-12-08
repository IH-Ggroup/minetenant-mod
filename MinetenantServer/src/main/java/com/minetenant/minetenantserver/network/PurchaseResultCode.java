package com.minetenant.minetenantserver.network;

/**
 * 購入要求の結果の種類。通信上は数値で送る。ClientとServerで同じ定義を持つ。
 * 一度付けた数値は変更しない。
 */
public enum PurchaseResultCode {
    /** serviceが受け付けた */
    ACCEPTED(0),
    /** IDの形式が不正 */
    INVALID_REQUEST(1),
    /** 同じrequestIdを別の商品に使った */
    REQUEST_ID_CONFLICT(2),
    /** そのplayerの別の購入が処理中 */
    BUSY(3),
    /** 結果が分からない(例外、timeoutなど) */
    UNKNOWN(4),
    /** 商品がすでに売却済み */
    SOLD(5),
    /** アカウントが未連携 */
    NOT_LINKED(6),
    /** 自分の出品物を購入しようとした */
    SELF_PURCHASE(7),
    /** 購入serviceとの通信に失敗した */
    SERVICE_ERROR(8);

    private final int id;

    PurchaseResultCode(int id) {
        this.id = id;
    }

    public int id() {
        return this.id;
    }

    /** 未知の数値は UNKNOWN として扱う(落とさない)。 */
    public static PurchaseResultCode fromId(int id) {
        for (PurchaseResultCode value : values()) {
            if (value.id == id) {
                return value;
            }
        }

        return UNKNOWN;
    }
}
