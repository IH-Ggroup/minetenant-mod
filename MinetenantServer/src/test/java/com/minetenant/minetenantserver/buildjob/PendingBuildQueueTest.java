package com.minetenant.minetenantserver.buildjob;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;

import com.minetenant.minetenantserver.buildjob.PendingBuildQueue.OfferResult;

class PendingBuildQueueTest {

    private final BuildJobRecords records = new InMemoryBuildJobRecords();
    private final List<BuildResult> results = new ArrayList<>();
    private final PendingBuildQueue queue = new PendingBuildQueue(records, results::add);

    static BuildJob job(String id, String token) {
        return new BuildJob(id, "store-a", "initial_build", 1, "minetenant:store/lv1", token,
                "2026-11-25T08:01:00Z");
    }

    private static BuildJob job(String id, String kind, int level, String template) {
        return new BuildJob(id, "store-a", kind, level, template, "t1", "2026-11-25T08:01:00Z");
    }

    private static BuildJob renewed(String id) {
        return new BuildJob(id, "store-a", "initial_build", 1, "minetenant:store/lv1", "t2",
                "2026-11-25T08:02:00Z");
    }

    @Test
    void 未処理jobは1回だけ入る() {
        assertEquals(OfferResult.QUEUED, queue.offer(job("j1", "t1")));
        assertEquals(OfferResult.LEASE_REPLACED, queue.offer(job("j1", "t1")));
        assertTrue(queue.take().isPresent());
        assertEquals(Optional.empty(), queue.take());
    }

    @Test
    void 受け取った順に取り出す() {
        queue.offer(job("j1", "t1"));
        queue.offer(job("j2", "t1"));
        assertEquals("j1", queue.take().orElseThrow().jobId());
        assertEquals("j2", queue.take().orElseThrow().jobId());
    }

    @Test
    void queue内の再配送は新しいtokenと期限に差し替える() {
        queue.offer(job("j1", "t1"));
        queue.offer(renewed("j1"));
        assertEquals(Optional.of(renewed("j1")), queue.find("j1"));
        assertEquals(Optional.of(renewed("j1")), queue.take());
        assertEquals(Optional.empty(), queue.take());
    }

    @Test
    void 処理中の再配送はtokenだけ差し替えて増やさない() {
        queue.offer(job("j1", "t1"));
        queue.take();
        assertEquals(OfferResult.LEASE_REPLACED, queue.offer(renewed("j1")));
        assertEquals(Optional.of(renewed("j1")), queue.find("j1"));
        assertEquals(Optional.empty(), queue.take());
    }

    @Test
    void completed確定後の再配送は適用しない() {
        queue.offer(job("j1", "t1"));
        queue.take();
        queue.confirmCompleted("j1");
        assertEquals(OfferResult.APPLIED, queue.offer(renewed("j1")));
        assertEquals(List.of(new BuildResult("j1", "t2", null)), results);
        assertEquals(Optional.empty(), queue.take());
    }

    @Test
    void failed確定後のretryは再びqueueへ入る() {
        queue.offer(job("j1", "t1"));
        queue.take();
        queue.confirmFailed("j1");
        assertEquals(OfferResult.QUEUED, queue.offer(renewed("j1")));
        assertEquals(Optional.of(renewed("j1")), queue.take());
    }

    @Test
    void 競合中のjobはworld処理しない() {
        records.markConflict("j1");
        assertEquals(OfferResult.CONFLICT, queue.offer(job("j1", "t1")));
        assertEquals(List.of(new BuildResult("j1", "t1", BuildFailureCode.SERVER_STATE_CONFLICT)), results);
        assertEquals(Optional.empty(), queue.take());
    }

    @Test
    void queue内のjobに競合が付いたら外す() {
        queue.offer(job("j1", "t1"));
        records.markConflict("j1");
        assertEquals(OfferResult.CONFLICT, queue.offer(renewed("j1")));
        assertEquals(Optional.empty(), queue.take());
    }

    @Test
    void 未知templateは失敗結果にする() {
        assertEquals(OfferResult.UNKNOWN_TEMPLATE,
                queue.offer(job("j1", "initial_build", 1, "minetenant:store/lv9")));
        assertEquals(OfferResult.UNKNOWN_TEMPLATE,
                queue.offer(job("j2", "initial_build", 2, "minetenant:store/lv1")));
        assertEquals(List.of(new BuildResult("j1", "t1", BuildFailureCode.TEMPLATE_NOT_AVAILABLE),
                new BuildResult("j2", "t1", BuildFailureCode.TEMPLATE_NOT_AVAILABLE)), results);
        assertEquals(Optional.empty(), queue.take());
    }

    @Test
    void lv2の増築は受け付ける() {
        assertEquals(OfferResult.QUEUED,
                queue.offer(job("j1", "level_upgrade", 2, "minetenant:store/lv2_upgrade")));
    }

    @Test
    void clear後は同じjobが再び入る() {
        queue.offer(job("j1", "t1"));
        queue.offer(job("j2", "t1"));
        queue.take();
        queue.clear();
        assertEquals(Optional.empty(), queue.take());
        assertEquals(OfferResult.QUEUED, queue.offer(job("j1", "t1")));
        assertEquals(OfferResult.QUEUED, queue.offer(job("j2", "t1")));
    }

    @Test
    void toStringにtokenを出さない() {
        assertFalse(job("j1", "bjl_secret").toString().contains("bjl_secret"));
        assertFalse(new BuildResult("j1", "bjl_secret", null).toString().contains("bjl_secret"));
    }
}
