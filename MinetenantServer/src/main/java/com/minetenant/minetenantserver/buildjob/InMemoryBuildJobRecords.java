package com.minetenant.minetenantserver.buildjob;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** メモリ上の仮実装。Serverを再起動すると消える。 */
public final class InMemoryBuildJobRecords implements BuildJobRecords {

    private final Set<String> applied = ConcurrentHashMap.newKeySet();
    private final Set<String> conflicts = ConcurrentHashMap.newKeySet();

    @Override
    public boolean isApplied(String jobId) {
        return applied.contains(jobId);
    }

    @Override
    public void markApplied(String jobId) {
        applied.add(jobId);
    }

    @Override
    public boolean hasConflict(String jobId) {
        return conflicts.contains(jobId);
    }

    @Override
    public void markConflict(String jobId) {
        conflicts.add(jobId);
    }
}
