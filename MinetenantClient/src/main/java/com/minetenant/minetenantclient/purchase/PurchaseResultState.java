package com.minetenant.minetenantclient.purchase;

import java.util.Objects;
import java.util.Optional;

/**
 * 購入結果画面の状態。GUIのスレッドからだけ使う。
 * 操作は1回しか通知しない(連打やEscとの重複で二重に画面遷移しない)。
 * 取引IDは成功のときだけ保持する。
 */
public class PurchaseResultState {

    /** 画面が外へ伝える操作。画面遷移は呼び出し側で行う。購入の再送はしない。 */
    public interface Listener {
        void onBackToList();

        void onLinkAccount();

        void onRecheck();
    }

    private final PurchaseResultViewModel viewModel;
    private final Optional<String> transactionId;
    private final Listener listener;

    private boolean done;

    private PurchaseResultState(PurchaseResultViewModel viewModel, Optional<String> transactionId, Listener listener) {
        this.viewModel = viewModel;
        this.transactionId = viewModel.completed() ? transactionId : Optional.empty();
        this.listener = listener;
    }

    public static PurchaseResultState open(PurchaseResultViewModel viewModel, Optional<String> transactionId,
            Listener listener) {
        Objects.requireNonNull(viewModel, "viewModel");
        Objects.requireNonNull(transactionId, "transactionId");
        Objects.requireNonNull(listener, "listener");

        return new PurchaseResultState(viewModel, transactionId, listener);
    }

    public PurchaseResultViewModel viewModel() {
        return this.viewModel;
    }

    public Optional<String> transactionId() {
        return this.transactionId;
    }

    /**
     * 主操作を実行する。
     *
     * @return 通知したら true
     */
    public boolean activatePrimary() {
        if (this.done) {
            return false;
        }

        // callbackが同期で返っても二重にならないよう、先に済みにする
        this.done = true;

        switch (this.viewModel.primaryAction()) {
            case LINK_ACCOUNT -> this.listener.onLinkAccount();
            case RECHECK -> this.listener.onRecheck();
            case BACK_TO_LIST -> this.listener.onBackToList();
        }

        return true;
    }

    /**
     * 画面を閉じて一覧へ戻る(Esc)。
     *
     * @return 通知したら true
     */
    public boolean close() {
        if (this.done) {
            return false;
        }

        this.done = true;
        this.listener.onBackToList();
        return true;
    }
}
