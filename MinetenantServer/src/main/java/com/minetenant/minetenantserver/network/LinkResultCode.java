package com.minetenant.minetenantserver.network;

/**
 * 連携結果の種類。通信上は数値で送る。ClientとServerで同じ定義を持つ。
 * 一度付けた数値は変更しない。
 */
public enum LinkResultCode {
    SUCCESS(0),
    /** コードが存在しない・形式が不正で受け付けられなかった */
    CODE_REJECTED(1),
    /** 上記以外の失敗 */
    UNKNOWN(2),
    /** コードの有効期限が切れている */
    CODE_EXPIRED(3),
    /** コードがすでに使用済み */
    CODE_USED(4),
    /** Webのアカウントがすでに別のMinecraftアカウントと連携済み */
    ACCOUNT_ALREADY_LINKED(5),
    /** このMinecraftアカウントがすでに別のWebアカウントと連携済み */
    UUID_ALREADY_LINKED(6),
    /** Serverの認証に失敗した(Server側の設定の問題) */
    AUTH_FAILED(7);

    private final int id;

    LinkResultCode(int id) {
        this.id = id;
    }

    public int id() {
        return this.id;
    }

    /** 未知の数値は UNKNOWN として扱う(落とさない)。 */
    public static LinkResultCode fromId(int id) {
        for (LinkResultCode value : values()) {
            if (value.id == id) {
                return value;
            }
        }

        return UNKNOWN;
    }
}
