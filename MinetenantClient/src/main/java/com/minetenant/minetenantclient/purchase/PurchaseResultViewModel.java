package com.minetenant.minetenantclient.purchase;

/**
 * 購入結果の表示内容。文言は翻訳キーだけを持つ。
 * completed は成功のときだけ true。
 */
public record PurchaseResultViewModel(PurchaseOutcome outcome, String titleKey, String messageKey,
        PurchaseAction primaryAction, boolean completed) {
}
