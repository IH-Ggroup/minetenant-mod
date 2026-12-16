package com.minetenant.minetenantserver.buildjob;

/** 適用済みと競合中のjobの記録。worldへの永続保存は #51・#54 で実装する。 */
public interface BuildJobRecords {

    boolean isApplied(String jobId);

    void markApplied(String jobId);

    boolean hasConflict(String jobId);

    void markConflict(String jobId);
}
