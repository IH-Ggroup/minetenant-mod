package com.minetenant.minetenantserver.network;

/**
 * 購入要求の結果の種類。通信上は数値で送る。ClientとServerで同じ定義を持つ。
 * 一度付けた数値は変更しない。
 */
public enum PurchaseResultCode {
    /** 購入が成立した */
    ACCEPTED(0),
    /** IDの形式が不正 */
    INVALID_REQUEST(1),
    /** 同じrequestIdを別の商品に使った */
    REQUEST_ID_CONFLICT(2),
    /** そのplayerの別の購入が処理中 */
    BUSY(3),
    /** 結果が分からない(例外、timeoutなど) */
    UNKNOWN(4),
    /** 接続中のplayerがWebアカウントに連携されていない */
    NOT_LINKED(5),
    /** 自分が出品した商品は購入できない */
    SELF_PURCHASE(6),
    /** 商品がすでに売り切れ */
    SOLD_OUT(7),
    /** 商品が存在しない、または削除された */
    NOT_FOUND(8),
    /** Serverの認証に失敗した(設定の問題) */
    AUTH_FAILED(9),
    /** 購入要求がHonoに送られていない(接続できないなど) */
    UNAVAILABLE(10),
    /** 上記以外の確定した失敗 */
    FAILED(11);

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
