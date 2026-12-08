package com.minetenant.minetenantclient.purchase;

import com.minetenant.minetenantclient.network.PurchaseResultCode;

/** 購入結果コードを、利用者向けの表示内容と次の操作に変換する。未知の値は結果不明にする。 */
public final class PurchaseErrorMapper {

    private static final String KEY_PREFIX = "minetenantclient.gui.purchase_result.";

    private PurchaseErrorMapper() {
    }

    public static PurchaseResultViewModel map(PurchaseResultCode code) {
        if (code == null) {
            return of(PurchaseOutcome.UNKNOWN, PurchaseAction.RECHECK);
        }

        return switch (code) {
            case ACCEPTED -> of(PurchaseOutcome.SUCCESS, PurchaseAction.BACK_TO_LIST);
            case SOLD_OUT -> of(PurchaseOutcome.SOLD, PurchaseAction.BACK_TO_LIST);
            case NOT_LINKED -> of(PurchaseOutcome.NOT_LINKED, PurchaseAction.LINK_ACCOUNT);
            case SELF_PURCHASE -> of(PurchaseOutcome.SELF_PURCHASE, PurchaseAction.BACK_TO_LIST);
            case UNAVAILABLE -> of(PurchaseOutcome.COMMUNICATION_FAILED, PurchaseAction.RECHECK);
            // 購入が成立していないと確定している失敗
            case INVALID_REQUEST, BUSY, REQUEST_ID_CONFLICT, NOT_FOUND, AUTH_FAILED, FAILED ->
                    of(PurchaseOutcome.NOT_PURCHASED, PurchaseAction.BACK_TO_LIST);
            case UNKNOWN -> of(PurchaseOutcome.UNKNOWN, PurchaseAction.RECHECK);
        };
    }

    private static PurchaseResultViewModel of(PurchaseOutcome outcome, PurchaseAction action) {
        String base = KEY_PREFIX + outcome.keyName();
        return new PurchaseResultViewModel(outcome, base + ".title", base + ".message", action,
                outcome == PurchaseOutcome.SUCCESS);
    }
}
