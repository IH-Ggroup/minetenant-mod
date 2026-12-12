package com.minetenant.minetenantserver.purchase;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import org.junit.jupiter.api.Test;

import com.minetenant.minetenantserver.network.PurchaseResultCode;

class PendingPurchaseRegistryTest {

    private static final String REQUEST_A = "11111111-1111-4111-8111-111111111111";
    private static final String REQUEST_B = "22222222-2222-4222-8222-222222222222";

    private static final Duration RETENTION = Duration.ofMinutes(10);

    private long nowNanos;
    private final PendingPurchaseRegistry registry =
            new PendingPurchaseRegistry(2, 3, RETENTION, () -> this.nowNanos);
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

        this.registry.complete(started.key(), started.operation(), PurchaseResultCode.ACCEPTED);
        assertEquals(PurchaseResultCode.ACCEPTED, existing.result().join());
    }

    @Test
    void sameRequestIdForAnotherProductConflicts() {
        this.start(this.buyer, REQUEST_A, "p1");

        assertInstanceOf(PendingPurchaseRegistry.Conflict.class, this.registry.admit(this.buyer, REQUEST_A, "p2"));
    }

    @Test
    void completionClearsPendingAndKeepsTheRecord() {
        PendingPurchaseRegistry.Started started = this.start(this.buyer, REQUEST_A, "p1");
        this.registry.complete(started.key(), started.operation(), PurchaseResultCode.ACCEPTED);

        // 別の購入を始められ、元の記録は結果が返る
        this.start(this.buyer, REQUEST_B, "p2");
        PendingPurchaseRegistry.Existing existing = assertInstanceOf(PendingPurchaseRegistry.Existing.class,
                this.registry.admit(this.buyer, REQUEST_A, "p1"));
        assertEquals(PurchaseResultCode.ACCEPTED, existing.result().join());
    }

    @Test
    void returnedFutureIsACopy() {
        PendingPurchaseRegistry.Started started = this.start(this.buyer, REQUEST_A, "p1");
        CompletableFuture<PurchaseResultCode> first = started.operation().result().copy();
        this.registry.complete(started.key(), started.operation(), PurchaseResultCode.ACCEPTED);

        PendingPurchaseRegistry.Existing existing = assertInstanceOf(PendingPurchaseRegistry.Existing.class,
                this.registry.admit(this.buyer, REQUEST_A, "p1"));
        assertNotSame(first, existing.result());
        existing.result().obtrudeValue(PurchaseResultCode.BUSY);

        assertEquals(PurchaseResultCode.ACCEPTED, ((PendingPurchaseRegistry.Existing) this.registry
                .admit(this.buyer, REQUEST_A, "p1")).result().join());
    }

    @Test
    void oldestCompletedRecordIsEvictedPerPlayerAndGlobally() {
        // 上限: playerごと2件、全体3件
        String[] ids = {"aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaa1", "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaa2",
                "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaa3"};
        for (String id : ids) {
            PendingPurchaseRegistry.Started started = this.start(this.buyer, id, "p1");
            this.registry.complete(started.key(), started.operation(), PurchaseResultCode.ACCEPTED);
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
            this.registry.complete(started.key(), started.operation(), PurchaseResultCode.ACCEPTED);
        }

        assertInstanceOf(PendingPurchaseRegistry.Started.class, this.registry.admit(players[0], ids[0], "p1"));
        assertInstanceOf(PendingPurchaseRegistry.Existing.class, this.registry.admit(players[3], ids[3], "p1"));
    }

    private void completeAs(PendingPurchaseRegistry.Started started, PurchaseResultCode code) {
        this.registry.complete(started.key(), started.operation(), code);
    }

    @Test
    void confirmedRecordExpiresAfterRetention() {
        PendingPurchaseRegistry.Started started = this.start(this.buyer, REQUEST_A, "p1");
        this.completeAs(started, PurchaseResultCode.ACCEPTED);

        this.nowNanos = RETENTION.toNanos() - 1;
        assertInstanceOf(PendingPurchaseRegistry.Existing.class, this.registry.admit(this.buyer, REQUEST_A, "p1"));

        this.nowNanos = RETENTION.toNanos();
        PendingPurchaseRegistry.Started again = this.start(this.buyer, REQUEST_A, "p1");
        assertFalse(again.operation().rechecked());
    }

    @Test
    void unknownRecordIsKeptPastRetentionAndRechecked() {
        this.completeAs(this.start(this.buyer, REQUEST_A, "p1"), PurchaseResultCode.UNKNOWN);

        this.nowNanos = RETENTION.toNanos() * 3;
        PendingPurchaseRegistry.Started recheck = this.start(this.buyer, REQUEST_A, "p1");

        assertTrue(recheck.operation().rechecked());
    }

    @Test
    void unknownIsRecheckedOnlyOnce() {
        this.completeAs(this.start(this.buyer, REQUEST_A, "p1"), PurchaseResultCode.UNKNOWN);

        PendingPurchaseRegistry.Started recheck = this.start(this.buyer, REQUEST_A, "p1");
        assertTrue(recheck.operation().rechecked());
        this.completeAs(recheck, PurchaseResultCode.UNKNOWN);

        PendingPurchaseRegistry.Existing saved = assertInstanceOf(PendingPurchaseRegistry.Existing.class,
                this.registry.admit(this.buyer, REQUEST_A, "p1"));
        assertEquals(PurchaseResultCode.UNKNOWN, saved.result().join());
    }

    @Test
    void recheckResolvesToTheConfirmedResult() {
        this.completeAs(this.start(this.buyer, REQUEST_A, "p1"), PurchaseResultCode.UNKNOWN);

        PendingPurchaseRegistry.Started recheck = this.start(this.buyer, REQUEST_A, "p1");
        PendingPurchaseRegistry.Existing sharing = assertInstanceOf(PendingPurchaseRegistry.Existing.class,
                this.registry.admit(this.buyer, REQUEST_A, "p1"));
        assertFalse(sharing.result().isDone());

        this.completeAs(recheck, PurchaseResultCode.ACCEPTED);
        assertEquals(PurchaseResultCode.ACCEPTED, sharing.result().join());
        assertEquals(PurchaseResultCode.ACCEPTED, ((PendingPurchaseRegistry.Existing) this.registry
                .admit(this.buyer, REQUEST_A, "p1")).result().join());
    }

    @Test
    void recheckForAnotherProductConflictsAndKeepsTheRecheck() {
        this.completeAs(this.start(this.buyer, REQUEST_A, "p1"), PurchaseResultCode.UNKNOWN);

        assertInstanceOf(PendingPurchaseRegistry.Conflict.class, this.registry.admit(this.buyer, REQUEST_A, "p2"));
        assertTrue(this.start(this.buyer, REQUEST_A, "p1").operation().rechecked());
    }

    @Test
    void recheckWaitsWhileAnotherPurchaseIsPending() {
        this.completeAs(this.start(this.buyer, REQUEST_A, "p1"), PurchaseResultCode.UNKNOWN);
        PendingPurchaseRegistry.Started other = this.start(this.buyer, REQUEST_B, "p2");

        assertInstanceOf(PendingPurchaseRegistry.Busy.class, this.registry.admit(this.buyer, REQUEST_A, "p1"));

        this.completeAs(other, PurchaseResultCode.ACCEPTED);
        assertTrue(this.start(this.buyer, REQUEST_A, "p1").operation().rechecked());
    }

    @Test
    void otherPlayersDoNotRecheckEachOthersRecords() {
        this.completeAs(this.start(this.buyer, REQUEST_A, "p1"), PurchaseResultCode.UNKNOWN);

        UUID other = UUID.randomUUID();
        assertFalse(this.start(other, REQUEST_A, "p1").operation().rechecked());
    }

    /** 保存・読込を記録するfake。 */
    private static final class FakeStore implements PendingPurchaseStore {
        List<Entry> toLoad = List.of();
        List<Entry> saved = new ArrayList<>();
        int saves;

        @Override
        public List<Entry> load() {
            return this.toLoad;
        }

        @Override
        public void save(List<Entry> entries) {
            this.saved = new ArrayList<>(entries);
            this.saves++;
        }
    }

    private final FakeStore store = new FakeStore();

    private PendingPurchaseRegistry withStore() {
        PendingPurchaseRegistry target = new PendingPurchaseRegistry(2, 3, RETENTION, () -> this.nowNanos);
        target.attach(this.store);
        return target;
    }

    @Test
    void pendingOperationIsSavedAndRemovedWhenConfirmed() {
        PendingPurchaseRegistry target = this.withStore();
        PendingPurchaseRegistry.Started started = assertInstanceOf(PendingPurchaseRegistry.Started.class,
                target.admit(this.buyer, REQUEST_A, "p1"));

        assertEquals(1, this.store.saved.size());
        PendingPurchaseStore.Entry entry = this.store.saved.get(0);
        assertEquals(this.buyer, entry.buyer());
        assertEquals(REQUEST_A, entry.requestId());
        assertEquals("p1", entry.productId());
        assertFalse(entry.rechecked());

        target.complete(started.key(), started.operation(), PurchaseResultCode.ACCEPTED);
        assertTrue(this.store.saved.isEmpty());
    }

    @Test
    void unknownResultStaysSavedAndRecheckIsRecorded() {
        PendingPurchaseRegistry target = this.withStore();
        PendingPurchaseRegistry.Started started = assertInstanceOf(PendingPurchaseRegistry.Started.class,
                target.admit(this.buyer, REQUEST_A, "p1"));
        target.complete(started.key(), started.operation(), PurchaseResultCode.UNKNOWN);
        assertEquals(1, this.store.saved.size());
        assertFalse(this.store.saved.get(0).rechecked());

        PendingPurchaseRegistry.Started recheck = assertInstanceOf(PendingPurchaseRegistry.Started.class,
                target.admit(this.buyer, REQUEST_A, "p1"));
        assertTrue(this.store.saved.get(0).rechecked());
        // 確認し直しでも、作成時刻は最初の操作のまま
        assertEquals(started.operation().createdAtMillis(), recheck.operation().createdAtMillis());

        target.complete(recheck.key(), recheck.operation(), PurchaseResultCode.SOLD_OUT);
        assertTrue(this.store.saved.isEmpty());
    }

    @Test
    void loadedOperationsCanBeRecheckedOnceWithTheSameRequest() {
        this.store.toLoad = List.of(
                new PendingPurchaseStore.Entry(this.buyer, REQUEST_A, "p1", false, 100L),
                new PendingPurchaseStore.Entry(this.buyer, REQUEST_B, "p2", true, 200L));
        PendingPurchaseRegistry target = this.withStore();

        // 再起動で処理中だった操作は、結果不明として1回だけ確認し直せる
        PendingPurchaseRegistry.Started recheck = assertInstanceOf(PendingPurchaseRegistry.Started.class,
                target.admit(this.buyer, REQUEST_A, "p1"));
        assertEquals(100L, recheck.operation().createdAtMillis());
        target.complete(recheck.key(), recheck.operation(), PurchaseResultCode.ACCEPTED);

        // 確認し直しを使用済みの操作は、保存した結果不明を返す
        PendingPurchaseRegistry.Existing used = assertInstanceOf(PendingPurchaseRegistry.Existing.class,
                target.admit(this.buyer, REQUEST_B, "p2"));
        assertEquals(PurchaseResultCode.UNKNOWN, used.result().join());
    }

    @Test
    void loadedOperationForAnotherProductConflicts() {
        this.store.toLoad = List.of(new PendingPurchaseStore.Entry(this.buyer, REQUEST_A, "p1", false, 1L));
        PendingPurchaseRegistry target = this.withStore();

        assertInstanceOf(PendingPurchaseRegistry.Conflict.class, target.admit(this.buyer, REQUEST_A, "p2"));
    }

    @Test
    void loadedOperationsRespectTheLimits() {
        List<PendingPurchaseStore.Entry> entries = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            entries.add(new PendingPurchaseStore.Entry(this.buyer, "request-" + i, "p1", false, i));
        }
        this.store.toLoad = entries;
        PendingPurchaseRegistry target = this.withStore();

        // プレイヤーごとの上限(2件)を超えた古い分は読み込まない
        PendingPurchaseRegistry.Started first = assertInstanceOf(PendingPurchaseRegistry.Started.class,
                target.admit(this.buyer, "request-0", "p1"));
        assertFalse(first.operation().rechecked());
    }

    @Test
    void anotherPlayersPendingPurchaseIsSavedSeparately() {
        PendingPurchaseRegistry target = this.withStore();
        target.admit(this.buyer, REQUEST_A, "p1");
        target.admit(UUID.randomUUID(), REQUEST_B, "p2");

        assertEquals(2, this.store.saved.size());
    }
}
