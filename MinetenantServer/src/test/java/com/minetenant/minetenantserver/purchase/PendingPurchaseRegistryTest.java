package com.minetenant.minetenantserver.purchase;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotSame;

import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import org.junit.jupiter.api.Test;

import com.minetenant.minetenantserver.network.PurchaseResult;
import com.minetenant.minetenantserver.network.PurchaseResultCode;

class PendingPurchaseRegistryTest {

    private static final String REQUEST_A = "11111111-1111-4111-8111-111111111111";
    private static final String REQUEST_B = "22222222-2222-4222-8222-222222222222";

    private final PendingPurchaseRegistry registry = new PendingPurchaseRegistry(2, 3);
    private final UUID buyer = UUID.randomUUID();

    private PendingPurchaseRegistry.Started start(UUID player, String requestId, String productId) {
        return assertInstanceOf(PendingPurchaseRegistry.Started.class, this.registry.admit(player, requestId, productId));
    }

    @Test
    void firstRequestStartsAndSecondPlayerRequestIsBusy() {
        this.start(this.buyer, REQUEST_A, "p1");

        assertInstanceOf(PendingPurchaseRegistry.Busy.class, this.registry.admit(this.buyer, REQUEST_B, "p2"));
    }

    @Test
    void resendWhilePendingSharesTheResult() {
        PendingPurchaseRegistry.Started started = this.start(this.buyer, REQUEST_A, "p1");

        PendingPurchaseRegistry.Existing existing = assertInstanceOf(PendingPurchaseRegistry.Existing.class,
                this.registry.admit(this.buyer, REQUEST_A, "p1"));
        assertFalse(existing.result().isDone());

        this.registry.complete(started.key(), started.operation(), PurchaseResult.of(PurchaseResultCode.ACCEPTED));
        assertEquals(PurchaseResult.of(PurchaseResultCode.ACCEPTED), existing.result().join());
    }

    @Test
    void sameRequestIdForAnotherProductConflicts() {
        this.start(this.buyer, REQUEST_A, "p1");

        assertInstanceOf(PendingPurchaseRegistry.Conflict.class, this.registry.admit(this.buyer, REQUEST_A, "p2"));
    }

    @Test
    void completionClearsPendingAndKeepsTheRecord() {
        PendingPurchaseRegistry.Started started = this.start(this.buyer, REQUEST_A, "p1");
        this.registry.complete(started.key(), started.operation(), PurchaseResult.of(PurchaseResultCode.UNKNOWN));

        // 別の購入を始められ、元の記録は結果が返る
        this.start(this.buyer, REQUEST_B, "p2");
        PendingPurchaseRegistry.Existing existing = assertInstanceOf(PendingPurchaseRegistry.Existing.class,
                this.registry.admit(this.buyer, REQUEST_A, "p1"));
        assertEquals(PurchaseResult.of(PurchaseResultCode.UNKNOWN), existing.result().join());
    }

    @Test
    void returnedFutureIsACopy() {
        PendingPurchaseRegistry.Started started = this.start(this.buyer, REQUEST_A, "p1");
        CompletableFuture<PurchaseResult> first = started.operation().result().copy();
        this.registry.complete(started.key(), started.operation(), PurchaseResult.of(PurchaseResultCode.ACCEPTED));

        PendingPurchaseRegistry.Existing existing = assertInstanceOf(PendingPurchaseRegistry.Existing.class,
                this.registry.admit(this.buyer, REQUEST_A, "p1"));
        assertNotSame(first, existing.result());
        existing.result().obtrudeValue(PurchaseResult.of(PurchaseResultCode.BUSY));

        assertEquals(PurchaseResult.of(PurchaseResultCode.ACCEPTED), ((PendingPurchaseRegistry.Existing) this.registry
                .admit(this.buyer, REQUEST_A, "p1")).result().join());
    }

    @Test
    void oldestCompletedRecordIsEvictedPerPlayerAndGlobally() {
        // 上限: playerごと2件、全体3件
        String[] ids = {"aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaa1", "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaa2",
                "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaa3"};
        for (String id : ids) {
            PendingPurchaseRegistry.Started started = this.start(this.buyer, id, "p1");
            this.registry.complete(started.key(), started.operation(), PurchaseResult.of(PurchaseResultCode.ACCEPTED));
        }

        // 最古の1件だけが消え、再送すると新規扱いになる
        assertInstanceOf(PendingPurchaseRegistry.Started.class, this.registry.admit(this.buyer, ids[0], "p1"));
    }

    @Test
    void globalLimitEvictsTheOldestRecord() {
        UUID[] players = {UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID()};
        String[] ids = {"bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbb1", "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbb2",
                "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbb3", "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbb4"};
        for (int i = 0; i < players.length; i++) {
            PendingPurchaseRegistry.Started started = this.start(players[i], ids[i], "p1");
            this.registry.complete(started.key(), started.operation(), PurchaseResult.of(PurchaseResultCode.ACCEPTED));
        }

        assertInstanceOf(PendingPurchaseRegistry.Started.class, this.registry.admit(players[0], ids[0], "p1"));
        assertInstanceOf(PendingPurchaseRegistry.Existing.class, this.registry.admit(players[3], ids[3], "p1"));
    }
}
