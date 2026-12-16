package com.minetenant.minetenantclient.purchase;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.minetenant.minetenantclient.network.PurchaseResult;
import com.minetenant.minetenantclient.network.PurchaseResultCode;

/** 購入確定1回につきrequestIdが1つだけ作られることを確認する。 */
class PurchasePacketClientTest {

    /** 送ったrequestIdを記録する送信口。 */
    private static final class FakeTransport implements PurchasePacketClient.Transport {
        final List<String> sent = new ArrayList<>();
        boolean sendable = true;
        boolean failing;
        /** 送信の直前に呼ぶ。送る前の状態を確認するために使う。 */
        Runnable beforeSend = () -> {
        };

        @Override
        public boolean canSend() {
            return this.sendable;
        }

        @Override
        public void send(String requestId, String productId) {
            this.beforeSend.run();
            if (this.failing) {
                throw new IllegalStateException("boom");
            }

            this.sent.add(requestId);
        }
    }

    private final FakeTransport transport = new FakeTransport();
    private final PurchasePacketClient client = new PurchasePacketClient(this.transport);
    private final List<PurchaseResultCode> results = new ArrayList<>();

    @Test
    void confirmSendsOneUuidV4() {
        assertTrue(client.confirm("p1", result -> results.add(result.code())));

        assertEquals(1, transport.sent.size());
        assertEquals(4, UUID.fromString(transport.sent.get(0)).version());
        assertTrue(results.isEmpty());
    }

    @Test
    void confirmWhilePendingIsIgnored() {
        client.confirm("p1", result -> results.add(result.code()));

        assertFalse(client.confirm("p1", result -> results.add(result.code())));
        assertFalse(client.confirm("p2", result -> results.add(result.code())));
        assertEquals(1, transport.sent.size());
        assertTrue(results.isEmpty());
    }

    @Test
    void matchingResponseReleasesPending() {
        client.confirm("p1", result -> results.add(result.code()));
        String first = transport.sent.get(0);

        client.onResponse(first, PurchaseResult.of(PurchaseResultCode.ACCEPTED));
        client.onResponse(first, PurchaseResult.of(PurchaseResultCode.ACCEPTED));

        assertEquals(List.of(PurchaseResultCode.ACCEPTED), results);
        assertTrue(client.confirm("p1", result -> results.add(result.code())));
        assertNotEquals(first, transport.sent.get(1));
    }

    @Test
    void unknownRequestIdIsIgnored() {
        client.confirm("p1", result -> results.add(result.code()));

        client.onResponse(UUID.randomUUID().toString(), PurchaseResult.of(PurchaseResultCode.ACCEPTED));

        assertTrue(results.isEmpty());
        assertFalse(client.confirm("p1", result -> results.add(result.code())));
    }

    @Test
    void cannotSendReportsUnavailable() {
        transport.sendable = false;

        assertTrue(client.confirm("p1", result -> results.add(result.code())));

        assertTrue(transport.sent.isEmpty());
        assertEquals(List.of(PurchaseResultCode.UNAVAILABLE), results);
        transport.sendable = true;
        assertTrue(client.confirm("p1", result -> results.add(result.code())));
        assertEquals(1, transport.sent.size());
    }

    @Test
    void sendFailureReportsUnknown() {
        transport.failing = true;

        client.confirm("p1", result -> results.add(result.code()));

        assertEquals(List.of(PurchaseResultCode.UNKNOWN), results);
        transport.failing = false;
        assertTrue(client.confirm("p1", result -> results.add(result.code())));
        assertEquals(1, transport.sent.size());
    }

    @Test
    void lateResponseAfterResetIsIgnoredAndTheSameRequestIdIsReused() {
        client.confirm("p1", result -> results.add(result.code()));
        String first = transport.sent.get(0);

        client.reset();
        client.onResponse(first, PurchaseResult.of(PurchaseResultCode.ACCEPTED));

        // 切断時に結果待ちだった操作は結果不明なので、同じ商品の確定では同じrequestIdで確認し直す
        assertTrue(results.isEmpty());
        assertTrue(client.confirm("p1", result -> results.add(result.code())));
        assertEquals(first, transport.sent.get(1));
    }

    /** メモリ上のfake。 */
    private static final class FakeStore implements UnresolvedPurchaseStore {
        final java.util.Map<String, Unresolved> data = new java.util.HashMap<>();

        @Override
        public java.util.Optional<Unresolved> load(String scope) {
            return java.util.Optional.ofNullable(this.data.get(scope));
        }

        @Override
        public void save(String scope, Unresolved operation) {
            this.data.put(scope, operation);
        }

        @Override
        public void clear(String scope) {
            this.data.remove(scope);
        }
    }

    private static final String SCOPE = "mc.example.com|7e780d76-3a6c-4c68-a88f-9c379ba38fef";

    private final FakeStore store = new FakeStore();
    private final PurchasePacketClient joined = new PurchasePacketClient(this.transport, this.store);
    private final List<String> recovered = new ArrayList<>();

    private void join() {
        this.joined.setRecoveryListener((productId, code) -> this.recovered.add(productId + ":" + code));
        this.joined.onJoin(SCOPE);
    }

    @Test
    void unknownResultKeepsTheRequestIdForTheSameProduct() {
        join();
        joined.confirm("p1", result -> results.add(result.code()));
        String first = transport.sent.get(0);

        joined.onResponse(first, PurchaseResult.of(PurchaseResultCode.UNKNOWN));
        assertEquals(first, store.data.get(SCOPE).requestId());

        assertTrue(joined.confirm("p1", result -> results.add(result.code())));
        assertEquals(List.of(first, first), transport.sent);
    }

    @Test
    void rapidConfirmsNeverCreateAnotherRequestId() {
        join();
        joined.confirm("p1", result -> results.add(result.code()));
        joined.onResponse(transport.sent.get(0), PurchaseResult.of(PurchaseResultCode.UNKNOWN));

        joined.confirm("p1", result -> results.add(result.code()));
        assertFalse(joined.confirm("p1", result -> results.add(result.code())));
        assertFalse(joined.confirm("p1", result -> results.add(result.code())));

        assertEquals(1, transport.sent.stream().distinct().count());
        assertEquals(2, transport.sent.size());
    }

    @Test
    void anotherProductUsesANewRequestIdAndDropsTheOldOperation() {
        join();
        joined.confirm("p1", result -> results.add(result.code()));
        String first = transport.sent.get(0);
        joined.onResponse(first, PurchaseResult.of(PurchaseResultCode.UNKNOWN));

        joined.confirm("p2", result -> results.add(result.code()));

        String second = transport.sent.get(1);
        assertNotEquals(first, second);
        // 古い操作は消え、新しい操作だけが(送る前に)保存される
        assertEquals(1, store.data.size());
        assertEquals(second, store.data.get(SCOPE).requestId());
        assertEquals("p2", joined.unresolvedProductId());
    }

    @Test
    void confirmedResultClearsTheSavedOperation() {
        join();
        joined.confirm("p1", result -> results.add(result.code()));
        String first = transport.sent.get(0);
        joined.onResponse(first, PurchaseResult.of(PurchaseResultCode.UNKNOWN));
        joined.confirm("p1", result -> results.add(result.code()));

        joined.onResponse(first, PurchaseResult.of(PurchaseResultCode.ACCEPTED));

        assertTrue(store.data.isEmpty());
        joined.confirm("p1", result -> results.add(result.code()));
        assertNotEquals(first, transport.sent.get(2));
    }

    @Test
    void disconnectWhileWaitingKeepsTheOperationForTheNextConnection() {
        join();
        joined.confirm("p1", result -> results.add(result.code()));
        String first = transport.sent.get(0);

        joined.reset();
        assertEquals(first, store.data.get(SCOPE).requestId());

        // 再接続すると、保存した操作を同じrequestIdで確認し直す
        join();
        assertEquals(List.of(first, first), transport.sent);
        joined.onResponse(first, PurchaseResult.of(PurchaseResultCode.ACCEPTED));
        assertEquals(List.of("p1:ACCEPTED"), recovered);
        assertTrue(store.data.isEmpty());
    }

    @Test
    void savedOperationSurvivesAClientRestart() {
        store.data.put(SCOPE, new UnresolvedPurchaseStore.Unresolved("saved-request", "p1", 1L));

        PurchasePacketClient restarted = new PurchasePacketClient(transport, store);
        restarted.onJoin(SCOPE);

        assertEquals(List.of("saved-request"), transport.sent);
    }

    @Test
    void recoveryStillUnknownKeepsTheOperationAndBlocksConfirmWhilePending() {
        store.data.put(SCOPE, new UnresolvedPurchaseStore.Unresolved("saved-request", "p1", 1L));
        join();

        assertFalse(joined.confirm("p1", result -> results.add(result.code())));
        joined.onResponse("saved-request", PurchaseResult.of(PurchaseResultCode.UNKNOWN));

        assertEquals(List.of("p1:UNKNOWN"), recovered);
        assertEquals("p1", joined.unresolvedProductId());
        assertEquals("saved-request", store.data.get(SCOPE).requestId());
    }

    @Test
    void joinWithoutSavedOperationOrWhenCannotSendSendsNothing() {
        join();
        assertTrue(transport.sent.isEmpty());

        joined.reset();
        store.data.put(SCOPE, new UnresolvedPurchaseStore.Unresolved("saved-request", "p1", 1L));
        transport.sendable = false;
        join();

        assertTrue(transport.sent.isEmpty());
        assertEquals("p1", joined.unresolvedProductId());
    }

    @Test
    void savedOperationsAreSeparatedByScope() {
        store.data.put("other-server|other-player", new UnresolvedPurchaseStore.Unresolved("other", "p1", 1L));

        join();

        assertTrue(transport.sent.isEmpty());
        assertEquals(null, joined.unresolvedProductId());
    }

    @Test
    void sendFailureKeepsAnExistingUnresolvedOperation() {
        store.data.put(SCOPE, new UnresolvedPurchaseStore.Unresolved("saved-request", "p1", 1L));
        transport.sendable = false;
        join();
        transport.sendable = true;
        transport.failing = true;

        joined.confirm("p1", result -> results.add(result.code()));

        assertEquals(List.of(PurchaseResultCode.UNKNOWN), results);
        assertEquals("saved-request", store.data.get(SCOPE).requestId());
    }

    @Test
    void requestIdIsSavedBeforeItIsSent() {
        join();
        List<String> savedWhenSending = new ArrayList<>();
        transport.beforeSend = () -> savedWhenSending.add(
                store.data.containsKey(SCOPE) ? store.data.get(SCOPE).requestId() : "none");

        joined.confirm("p1", result -> results.add(result.code()));

        assertEquals(List.of(transport.sent.get(0)), savedWhenSending);
    }

    @Test
    void crashBeforeTheResponseStillAllowsCheckingWithTheSameRequestId() {
        join();
        joined.confirm("p1", result -> results.add(result.code()));
        String first = transport.sent.get(0);

        // 切断処理もUNKNOWNの受信も動かないまま、Clientが強制終了した
        PurchasePacketClient restarted = new PurchasePacketClient(transport, store);
        restarted.onJoin(SCOPE);

        assertEquals(List.of(first, first), transport.sent);
    }

    @Test
    void failedSendRemovesTheRecordOfANewOperation() {
        join();
        transport.failing = true;

        joined.confirm("p1", result -> results.add(result.code()));

        assertEquals(List.of(PurchaseResultCode.UNKNOWN), results);
        assertTrue(store.data.isEmpty());
        assertEquals(null, joined.unresolvedProductId());
    }

    @Test
    void failedRecoverySendKeepsTheSavedOperation() {
        store.data.put(SCOPE, new UnresolvedPurchaseStore.Unresolved("saved-request", "p1", 1L));
        transport.failing = true;

        join();

        assertEquals("saved-request", store.data.get(SCOPE).requestId());
        assertEquals("p1", joined.unresolvedProductId());
    }

    @Test
    void recheckThatDoesNotSettleTheOutcomeKeepsTheRequestId() {
        for (PurchaseResultCode code : List.of(PurchaseResultCode.UNAVAILABLE, PurchaseResultCode.BUSY,
                PurchaseResultCode.AUTH_FAILED)) {
            store.data.put(SCOPE, new UnresolvedPurchaseStore.Unresolved("saved-request", "p1", 1L));
            join();
            joined.onResponse("saved-request", PurchaseResult.of(code));

            assertEquals("saved-request", store.data.get(SCOPE).requestId(), code.name());
            assertTrue(joined.confirm("p1", result -> results.add(result.code())));
            assertEquals("saved-request", transport.sent.get(transport.sent.size() - 1), code.name());

            // 利用者の確定による確認し直しでも同じ
            joined.onResponse("saved-request", PurchaseResult.of(code));
            assertEquals("saved-request", store.data.get(SCOPE).requestId(), code.name());
            joined.reset();
        }
    }

    @Test
    void newOperationThatWasNotAcceptedIsDropped() {
        join();
        for (PurchaseResultCode code : List.of(PurchaseResultCode.UNAVAILABLE, PurchaseResultCode.BUSY,
                PurchaseResultCode.AUTH_FAILED)) {
            joined.confirm("p1", result -> results.add(result.code()));
            joined.onResponse(transport.sent.get(transport.sent.size() - 1), PurchaseResult.of(code));

            assertTrue(store.data.isEmpty(), code.name());
            assertEquals(null, joined.unresolvedProductId(), code.name());
        }
    }
}
