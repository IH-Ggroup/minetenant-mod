package com.minetenant.minetenantclient.purchase;

import java.util.Optional;

/**
 * 結果不明の購入操作の保存先。接続先Serverとplayer UUIDから作ったscopeごとに、最大1件を持つ。
 * 切断・Client再起動をまたいで、同じrequestIdで確認し直すために使う。
 * 保存するのはrequestId・productId・作成時刻だけで、token・価格・個人情報は含めない。
 */
public interface UnresolvedPurchaseStore {

    record Unresolved(String requestId, String productId, long createdAtMillis) {
    }

    /** 読めない場合も例外にせず、保存なしとして扱う。 */
    Optional<Unresolved> load(String scope);

    /** 失敗しても例外にしない(購入自体は止めない)。 */
    void save(String scope, Unresolved operation);

    void clear(String scope);

    /** 保存しない。 */
    UnresolvedPurchaseStore NONE = new UnresolvedPurchaseStore() {
        @Override
        public Optional<Unresolved> load(String scope) {
            return Optional.empty();
        }

        @Override
        public void save(String scope, Unresolved operation) {
        }

        @Override
        public void clear(String scope) {
        }
    };
}
