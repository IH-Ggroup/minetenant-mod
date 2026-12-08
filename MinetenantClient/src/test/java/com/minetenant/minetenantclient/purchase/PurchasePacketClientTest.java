package com.minetenant.minetenantclient.purchase;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.minetenant.minetenantclient.network.PurchaseResultCode;

/** 購入確定1回につきrequestIdが1つだけ作られることを確認する。 */
class PurchasePacketClientTest {

    /** 送ったrequestIdを記録する送信口。 */
    private static final class FakeTransport implements PurchasePacketClient.Transport {
        final List<String> sent = new ArrayList<>();
        boolean sendable = true;
        boolean failing;

        @Override
        public boolean canSend() {
            return this.sendable;
        }

        @Override
        public void send(String requestId, String productId) {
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
        assertTrue(client.confirm("p1", results::add));

        assertEquals(1, transport.sent.size());
        assertEquals(4, UUID.fromString(transport.sent.get(0)).version());
        assertTrue(results.isEmpty());
    }

    @Test
    void confirmWhilePendingIsIgnored() {
        client.confirm("p1", results::add);

        assertFalse(client.confirm("p1", results::add));
        assertFalse(client.confirm("p2", results::add));
        assertEquals(1, transport.sent.size());
        assertTrue(results.isEmpty());
    }

    @Test
    void matchingResponseReleasesPending() {
        client.confirm("p1", results::add);
        String first = transport.sent.get(0);

        client.onResponse(first, PurchaseResultCode.ACCEPTED);
        client.onResponse(first, PurchaseResultCode.ACCEPTED);

        assertEquals(List.of(PurchaseResultCode.ACCEPTED), results);
        assertTrue(client.confirm("p1", results::add));
        assertNotEquals(first, transport.sent.get(1));
    }

    @Test
    void unknownRequestIdIsIgnored() {
        client.confirm("p1", results::add);

        client.onResponse(UUID.randomUUID().toString(), PurchaseResultCode.ACCEPTED);

        assertTrue(results.isEmpty());
        assertFalse(client.confirm("p1", results::add));
    }

    @Test
    void cannotSendReportsServiceError() {
        transport.sendable = false;

        assertTrue(client.confirm("p1", results::add));

        assertTrue(transport.sent.isEmpty());
        assertEquals(List.of(PurchaseResultCode.SERVICE_ERROR), results);
        transport.sendable = true;
        assertTrue(client.confirm("p1", results::add));
        assertEquals(1, transport.sent.size());
    }

    @Test
    void sendFailureReportsUnknown() {
        transport.failing = true;

        client.confirm("p1", results::add);

        assertEquals(List.of(PurchaseResultCode.UNKNOWN), results);
        transport.failing = false;
        assertTrue(client.confirm("p1", results::add));
        assertEquals(1, transport.sent.size());
    }

    @Test
    void lateResponseAfterResetIsIgnored() {
        client.confirm("p1", results::add);
        String first = transport.sent.get(0);

        client.reset();
        client.onResponse(first, PurchaseResultCode.ACCEPTED);

        assertTrue(results.isEmpty());
        assertTrue(client.confirm("p1", results::add));
        assertNotEquals(first, transport.sent.get(1));
    }
}
