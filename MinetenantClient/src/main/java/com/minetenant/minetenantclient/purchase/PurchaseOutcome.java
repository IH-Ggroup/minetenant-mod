package com.minetenant.minetenantclient.purchase;

/** 購入結果の画面向けの分類。 */
public enum PurchaseOutcome {
    SUCCESS, SOLD, NOT_LINKED, SELF_PURCHASE, NOT_PURCHASED, COMMUNICATION_FAILED, UNKNOWN;

    /** 翻訳キーの末尾に使う名前。 */
    public String keyName() {
        return name().toLowerCase(java.util.Locale.ROOT);
    }
}
