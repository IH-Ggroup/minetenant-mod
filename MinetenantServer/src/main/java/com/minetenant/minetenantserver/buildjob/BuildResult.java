package com.minetenant.minetenantserver.buildjob;

/** ACKで報告する建築結果。failureCodeがnullなら完了。 */
public record BuildResult(String jobId, String leaseToken, BuildFailureCode failureCode) {

    @Override
    public String toString() {
        return "BuildResult[jobId=" + jobId + ", leaseToken=****, failureCode=" + failureCode + "]";
    }
}
