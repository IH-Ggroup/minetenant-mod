package com.minetenant.minetenantserver.buildjob;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/**
 * 検証前の建築jobを受け取り順に持つ。同じjobIdはqueued・処理中・適用済みのどれでも二重に入れない。
 * 配送はat-least-onceなので、再配送では新しいlease tokenへの差し替えだけを行う。
 */
public final class PendingBuildQueue {

    public enum OfferResult {
        QUEUED, LEASE_REPLACED, APPLIED, CONFLICT, UNKNOWN_TEMPLATE
    }

    private final BuildJobRecords records;
    private final BuildResultSink sink;
    private final Map<String, BuildJob> queued = new LinkedHashMap<>();
    private final Map<String, BuildJob> inFlight = new HashMap<>();

    public PendingBuildQueue(BuildJobRecords records, BuildResultSink sink) {
        this.records = records;
        this.sink = sink;
    }

    public synchronized OfferResult offer(BuildJob job) {
        String id = job.jobId();
        if (records.hasConflict(id)) {
            queued.remove(id);
            inFlight.remove(id);
            sink.submit(new BuildResult(id, job.leaseToken(), BuildFailureCode.SERVER_STATE_CONFLICT));
            return OfferResult.CONFLICT;
        }
        if (records.isApplied(id)) {
            // worldは変更せず、新しいtokenで完了を報告し直す
            sink.submit(new BuildResult(id, job.leaseToken(), null));
            return OfferResult.APPLIED;
        }
        if (queued.replace(id, job) != null || inFlight.replace(id, job) != null) {
            return OfferResult.LEASE_REPLACED;
        }
        if (!isAllowedTemplate(job)) {
            sink.submit(new BuildResult(id, job.leaseToken(), BuildFailureCode.TEMPLATE_NOT_AVAILABLE));
            return OfferResult.UNKNOWN_TEMPLATE;
        }
        queued.put(id, job);
        return OfferResult.QUEUED;
    }

    /** 先頭のjobを処理中へ移して返す。 */
    public synchronized Optional<BuildJob> take() {
        var iterator = queued.values().iterator();
        if (!iterator.hasNext()) {
            return Optional.empty();
        }
        BuildJob job = iterator.next();
        iterator.remove();
        inFlight.put(job.jobId(), job);
        return Optional.of(job);
    }

    /** queue内か処理中のjobを最新のleaseで返す。ACKにはこのtokenを使う。 */
    public synchronized Optional<BuildJob> find(String jobId) {
        BuildJob job = queued.get(jobId);
        return Optional.ofNullable(job != null ? job : inFlight.get(jobId));
    }

    /** 完了のACKが200で確定した後に呼ぶ。以後このjobは適用しない。 */
    public synchronized void confirmCompleted(String jobId) {
        records.markApplied(jobId);
        queued.remove(jobId);
        inFlight.remove(jobId);
    }

    /** 失敗のACKが200で確定した後に呼ぶ。Webで再試行されたら再びqueueへ入る。 */
    public synchronized void confirmFailed(String jobId) {
        queued.remove(jobId);
        inFlight.remove(jobId);
    }

    /** queueと処理中を空にする(Server停止用)。適用済み・競合の記録は残す。 */
    public synchronized void clear() {
        queued.clear();
        inFlight.clear();
    }

    /** api.mdの承認済みtemplate。増やすときはBackendと同じreleaseで追加する。 */
    private static boolean isAllowedTemplate(BuildJob job) {
        return switch (job.templateId()) {
            case "minetenant:store/lv1" -> job.kind().equals("initial_build") && job.targetLevel() == 1;
            case "minetenant:store/lv2_upgrade" -> job.kind().equals("level_upgrade") && job.targetLevel() == 2;
            default -> false;
        };
    }
}
