package com.minetenant.minetenantserver.purchase;

import java.util.List;
import java.util.UUID;

/**
 * 結果が分かっていない購入操作の保存先。Serverを再起動しても、同じrequestIdで確認し直せるようにする。
 * 保存するのは購入者・requestId・商品ID・再確認の使用済み・作成時刻だけで、tokenや価格は含めない。
 */
interface PendingPurchaseStore {

    /**
     * @param rechecked     手動の再確認を使用済みか
     * @param createdAtMillis 操作を作った時刻(epoch millis)
     */
    record Entry(UUID buyer, String requestId, String productId, boolean rechecked, long createdAtMillis) {
    }

    /** 保存済みの操作を読む。読めない場合も例外にせず、読める分だけ返す。 */
    List<Entry> load();

    /** 未解決の操作の全体を保存する。失敗しても例外にしない(購入自体は止めない)。 */
    void save(List<Entry> entries);

    /** 保存しない。保存先が決まる前の既定。 */
    PendingPurchaseStore NONE = new PendingPurchaseStore() {
        @Override
        public List<Entry> load() {
            return List.of();
        }

        @Override
        public void save(List<Entry> entries) {
        }
    };
}
