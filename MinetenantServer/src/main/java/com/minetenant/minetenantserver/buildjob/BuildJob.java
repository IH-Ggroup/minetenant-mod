package com.minetenant.minetenantserver.buildjob;

/** claimで受け取る建築job。座標やNBTは持たない。leaseTokenはServerの外へ出さない。 */
public record BuildJob(
        String jobId,
        String storeId,
        String kind,
        int targetLevel,
        String templateId,
        String leaseToken,
        String leaseExpiresAt) {

    /** 必要な項目がそろっているか。欠けたresponseはjobとして扱わない。 */
    public boolean isComplete() {
        return present(jobId) && present(storeId) && present(kind) && targetLevel > 0
                && present(templateId) && present(leaseToken) && present(leaseExpiresAt);
    }

    private static boolean present(String value) {
        return value != null && !value.isBlank();
    }

    @Override
    public String toString() {
        return "BuildJob[jobId=" + jobId + ", storeId=" + storeId + ", kind=" + kind
                + ", targetLevel=" + targetLevel + ", templateId=" + templateId
                + ", leaseToken=****, leaseExpiresAt=" + leaseExpiresAt + "]";
    }
}
