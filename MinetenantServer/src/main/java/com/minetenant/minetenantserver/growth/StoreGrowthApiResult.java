package com.minetenant.minetenantserver.growth;

/**
 * 店舗成長取得の結果。成功時だけスナップショットを持ち、失敗時は理由だけを持つ(snapshotはnull)。
 */
public record StoreGrowthApiResult(Code code, StoreGrowthSnapshot snapshot) {

    public enum Code {
        SUCCESS,
        /** storeIdが不正でHonoへ問い合わせなかった */
        INVALID_REQUEST,
        /** Honoの認証失敗。Serverの設定問題 */
        UNAUTHORIZED,
        /** 店舗が存在しない(404) */
        STORE_NOT_FOUND,
        /** Hono側のエラー(5xx) */
        SERVER_ERROR,
        /** Honoへの要求がタイムアウトした */
        TIMEOUT,
        /** 上記以外の失敗(契約外の応答を含む) */
        UNKNOWN
    }

    public StoreGrowthApiResult {
        if ((code == Code.SUCCESS) != (snapshot != null)) {
            throw new IllegalArgumentException("snapshot must exist only on success");
        }
    }

    public static StoreGrowthApiResult success(StoreGrowthSnapshot snapshot) {
        return new StoreGrowthApiResult(Code.SUCCESS, snapshot);
    }

    public static StoreGrowthApiResult failure(Code code) {
        return new StoreGrowthApiResult(code, null);
    }

    public boolean isSuccess() {
        return this.code == Code.SUCCESS;
    }
}
