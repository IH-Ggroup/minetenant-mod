package com.minetenant.minetenantclient.purchase;

/** 結果画面から進める次の操作。 */
public enum PurchaseAction {
    /** 商品一覧へ戻る */
    BACK_TO_LIST,
    /** アカウント連携画面へ進む */
    LINK_ACCOUNT,
    /** 購入を再送せず、商品の状態を確認し直す */
    RECHECK
}
