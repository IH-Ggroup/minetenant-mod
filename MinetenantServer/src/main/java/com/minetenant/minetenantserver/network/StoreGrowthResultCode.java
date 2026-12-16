package com.minetenant.minetenantserver.network;

import com.minetenant.minetenantserver.growth.StoreGrowthApiResult;

/**
 * 店舗成長取得の結果の種類。通信上は数値で送る。ClientとServerで同じ定義を持つ。
 * 一度付けた数値は変更しない。
 */
public enum StoreGrowthResultCode {
    SUCCESS(0),
    /** 入力(player・storeId)が不正でHonoへ問い合わせなかった */
    INVALID_REQUEST(1),
    /** Honoの認証失敗。Serverの設定問題 */
    UNAUTHORIZED(2),
    /** 店舗が存在しない(404) */
    STORE_NOT_FOUND(3),
    /** Hono側のエラー(5xx) */
    SERVER_ERROR(4),
    /** Honoへの要求がタイムアウトした */
    TIMEOUT(5),
    /** 上記以外の失敗 */
    UNKNOWN(6);

    private final int id;

    StoreGrowthResultCode(int id) {
        this.id = id;
    }

    public int id() {
        return this.id;
    }

    /** 未知の数値は UNKNOWN として扱う(落とさない)。 */
    public static StoreGrowthResultCode fromId(int id) {
        for (StoreGrowthResultCode value : values()) {
            if (value.id == id) {
                return value;
            }
        }

        return UNKNOWN;
    }

    public static StoreGrowthResultCode from(StoreGrowthApiResult.Code code) {
        return switch (code) {
            case SUCCESS -> SUCCESS;
            case INVALID_REQUEST -> INVALID_REQUEST;
            case UNAUTHORIZED -> UNAUTHORIZED;
            case STORE_NOT_FOUND -> STORE_NOT_FOUND;
            case SERVER_ERROR -> SERVER_ERROR;
            case TIMEOUT -> TIMEOUT;
            case UNKNOWN -> UNKNOWN;
        };
    }
}
