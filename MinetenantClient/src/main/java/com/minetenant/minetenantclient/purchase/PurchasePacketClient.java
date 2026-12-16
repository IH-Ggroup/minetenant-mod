package com.minetenant.minetenantclient.purchase;

import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

import com.minetenant.minetenantclient.network.PurchaseResult;
import com.minetenant.minetenantclient.network.PurchaseResultCode;
import com.minetenant.minetenantclient.purchase.UnresolvedPurchaseStore.Unresolved;

/**
 * 購入確定をrequestId付きでServerへ送り、同じrequestIdの結果をcallbackへ返す。
 * requestIdは確定1回につき1つだけ作り、送る前に保存する(応答の前にClientが強制終了しても確認し直せるように)。
 * 結果が確定するまでは同じrequestIdを保持して、同じ商品の確定・再接続では同じrequestIdで確認し直す。新しい取引は作らない。
 * Minecraftのクラスには依存しない(実際の送信は Transport が担当)。クライアントスレッドからだけ使う。
 */
public class PurchasePacketClient {

    /** packetの送信口。 */
    public interface Transport {

        /** Server側が購入packetを受け付けられる状態か(接続中で、Server MODが入っているか)。 */
        boolean canSend();

        void send(String requestId, String productId);
    }

    /** known: 保存済み(結果不明)の操作を送り直している。 */
    private record Pending(Unresolved operation, boolean known, Consumer<PurchaseResult> onResult) {
    }

    private final Transport transport;
    private final UnresolvedPurchaseStore store;
    private Pending pending;
    /** 結果が分かっていない操作。接続先Server・player UUIDごとに1件。 */
    private Unresolved unresolved;
    /** 保存先の区別。接続中だけ持つ。nullの間は保存しない。 */
    private String scope;
    private BiConsumer<String, PurchaseResultCode> recoveryListener = (productId, code) -> {
    };

    public PurchasePacketClient(Transport transport) {
        this(transport, UnresolvedPurchaseStore.NONE);
    }

    public PurchasePacketClient(Transport transport, UnresolvedPurchaseStore store) {
        this.transport = transport;
        this.store = store;
    }

    /** 再接続時の確認し直しの結果を受け取る。引数は商品IDと結果。 */
    public void setRecoveryListener(BiConsumer<String, PurchaseResultCode> listener) {
        this.recoveryListener = listener;
    }

    /** 結果が分かっていない操作の商品ID。なければnull。 */
    public String unresolvedProductId() {
        return this.unresolved == null ? null : this.unresolved.productId();
    }

    /**
     * 接続したときに呼ぶ。保存した結果不明の操作があれば、同じrequestIdで確認し直す。
     *
     * @param scope 接続先Serverとplayer UUIDから作った文字列
     */
    public void onJoin(String scope) {
        this.scope = scope;
        this.unresolved = this.store.load(scope).orElse(null);

        if (this.unresolved == null || this.pending != null || !this.transport.canSend()) {
            return;
        }

        Unresolved operation = this.unresolved;
        this.send(operation, true, result -> this.recoveryListener.accept(operation.productId(), result.code()));
    }

    /**
     * 購入を要求する。送れない場合は onResult に UNKNOWN を返す。
     * 結果不明の操作と同じ商品なら、同じrequestIdで確認し直す。別の商品なら、古い操作は手放して新しいrequestIdを作る。
     *
     * @return 結果待ちの要求があり、今回の確定を無視した場合は false
     */
    public boolean confirm(String productId, Consumer<PurchaseResult> onResult) {
        if (this.pending != null) {
            return false;
        }

        // 何も送っていないので、結果不明ではなく通信失敗にする
        if (!this.transport.canSend()) {
            onResult.accept(PurchaseResult.of(PurchaseResultCode.UNAVAILABLE));
            return true;
        }

        Unresolved operation;
        boolean known = this.unresolved != null && this.unresolved.productId().equals(productId);
        if (known) {
            operation = this.unresolved;
        } else {
            if (this.unresolved != null) {
                this.forget();
            }
            operation = new Unresolved(UUID.randomUUID().toString(), productId, System.currentTimeMillis());
        }

        if (!this.send(operation, known, onResult)) {
            onResult.accept(PurchaseResult.of(PurchaseResultCode.UNKNOWN));
        }

        return true;
    }

    /**
     * @param known 保存済み(結果不明)の操作を送り直す場合はtrue
     */
    private boolean send(Unresolved operation, boolean known, Consumer<PurchaseResult> onResult) {
        this.pending = new Pending(operation, known, onResult);

        // 送る前に保存する。応答や切断処理の前にClientが終了しても、同じrequestIdで確認し直せる
        if (!known) {
            this.remember(operation);
        }

        try {
            this.transport.send(operation.requestId(), operation.productId());
            return true;
        } catch (RuntimeException e) {
            // 送れていないので、新しい操作は結果不明にしない。保存済みの操作は残す
            this.pending = null;
            if (!known) {
                this.forget();
            }
            return false;
        }
    }

    /** Serverからの結果を受けたときに呼ぶ。待っていないrequestIdは無視する。 */
    public void onResponse(String requestId, PurchaseResult result) {
        Pending request = this.pending;

        if (request == null || !request.operation().requestId().equals(requestId)) {
            return;
        }

        this.pending = null;
        if (isUnsettled(result.code(), request.known())) {
            this.remember(request.operation());
        } else {
            this.forget();
        }
        request.onResult().accept(result);
    }

    /**
     * 元の購入の結果がまだ分からないか。確認し直しでは、今回の要求が受け付けられなくても
     * (通信失敗・処理中・認証失敗)、元の購入が成立したかどうかは分からない。
     */
    private static boolean isUnsettled(PurchaseResultCode code, boolean known) {
        return switch (code) {
            case UNKNOWN -> true;
            case UNAVAILABLE, BUSY, AUTH_FAILED -> known;
            default -> false;
        };
    }

    /** 切断時に呼ぶ。結果待ちだった要求は、処理されたか分からないので、同じrequestIdで確認し直せるよう残す。 */
    public void reset() {
        if (this.pending != null) {
            this.remember(this.pending.operation());
            this.pending = null;
        }

        // 次の接続で、保存先から読み直す
        if (this.scope != null) {
            this.scope = null;
            this.unresolved = null;
        }
    }

    private void remember(Unresolved operation) {
        this.unresolved = operation;
        if (this.scope != null) {
            this.store.save(this.scope, operation);
        }
    }

    private void forget() {
        this.unresolved = null;
        if (this.scope != null) {
            this.store.clear(this.scope);
        }
    }
}
