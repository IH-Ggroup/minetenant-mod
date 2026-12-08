package com.minetenant.minetenantclient.purchase;

import java.util.UUID;
import java.util.function.Consumer;

import com.minetenant.minetenantclient.network.PurchaseResult;
import com.minetenant.minetenantclient.network.PurchaseResultCode;

/**
 * 購入確定をrequestId付きでServerへ送り、同じrequestIdの結果をcallbackへ返す。
 * requestIdは確定1回につき1つだけ作り、結果が返るか切断するまで保持する。時間切れや再送は行わない。
 * Minecraftのクラスには依存しない(実際の送信は Transport が担当)。クライアントスレッドからだけ使う。
 */
public class PurchasePacketClient {

    /** packetの送信口。 */
    public interface Transport {

        /** Server側が購入packetを受け付けられる状態か(接続中で、Server MODが入っているか)。 */
        boolean canSend();

        void send(String requestId, String productId);
    }

    private record Pending(String requestId, Consumer<PurchaseResult> onResult) {
    }

    private final Transport transport;
    private Pending pending;

    public PurchasePacketClient(Transport transport) {
        this.transport = transport;
    }

    /**
     * 購入を要求する。送れない場合は onResult に UNKNOWN を返す。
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

        Pending request = new Pending(UUID.randomUUID().toString(), onResult);
        this.pending = request;

        try {
            this.transport.send(request.requestId(), productId);
        } catch (RuntimeException e) {
            this.pending = null;
            onResult.accept(PurchaseResult.of(PurchaseResultCode.UNKNOWN));
        }

        return true;
    }

    /** Serverからの結果を受けたときに呼ぶ。待っていないrequestIdは無視する。 */
    public void onResponse(String requestId, PurchaseResult result) {
        Pending request = this.pending;

        if (request == null || !request.requestId().equals(requestId)) {
            return;
        }

        this.pending = null;
        request.onResult().accept(result);
    }

    /** 切断時に、結果待ちの要求を結果なしで捨てる。 */
    public void reset() {
        this.pending = null;
    }
}
