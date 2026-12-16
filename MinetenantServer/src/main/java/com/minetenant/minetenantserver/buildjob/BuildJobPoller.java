package com.minetenant.minetenantserver.buildjob;

import java.time.Duration;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.minetenant.minetenantserver.catalog.PollScheduler;
import com.minetenant.minetenantserver.http.HonoApiClient;
import com.minetenant.minetenantserver.http.PostOutcome;

/**
 * 建築jobを一定間隔でclaimしてPendingBuildQueueへ渡す。前回が未完了なら次回はskipする。
 * 認証エラーは設定を直すまで再送しないため、pollを止める。その他の失敗は次の回でやり直す。
 */
public final class BuildJobPoller {

    private static final Logger LOGGER = LoggerFactory.getLogger("minetenantserver");
    private static final String CLAIM_PATH = "/api/v1/minecraft/build-jobs/claim";

    private final Supplier<CompletableFuture<PostOutcome<Optional<BuildJob>>>> claim;
    private final PendingBuildQueue queue;
    private final PollScheduler scheduler;
    private final Duration interval;
    private Runnable cancel;
    private boolean running;
    /** start/stopのたびに増やす。停止前に送ったclaimの遅れた応答を捨てるために使う。 */
    private int epoch;

    public BuildJobPoller(Supplier<CompletableFuture<PostOutcome<Optional<BuildJob>>>> claim,
            PendingBuildQueue queue, PollScheduler scheduler, Duration interval) {
        this.claim = claim;
        this.queue = queue;
        this.scheduler = scheduler;
        this.interval = interval;
    }

    public static Supplier<CompletableFuture<PostOutcome<Optional<BuildJob>>>> claimFrom(HonoApiClient client) {
        return () -> client.postNullable(CLAIM_PATH, UUID.randomUUID().toString(), BuildJob.class);
    }

    public synchronized void start() {
        if (cancel != null) {
            return;
        }
        epoch++;
        running = false;
        cancel = scheduler.scheduleAtFixedRate(this::pollOnce, interval);
        pollOnce();
    }

    public synchronized void stop() {
        if (cancel == null) {
            return;
        }
        cancel.run();
        cancel = null;
        epoch++;
    }

    /** 非ブロッキング。停止中と前回が未完了の間は何もしない。例外は外へ出さない(scheduleが止まるため)。 */
    private synchronized void pollOnce() {
        if (cancel == null || running) {
            return;
        }
        running = true;
        int myEpoch = epoch;
        try {
            claim.get().whenComplete((outcome, error) -> handle(myEpoch, outcome, error));
        } catch (RuntimeException e) {
            running = false;
            LOGGER.warn("Build job claim threw: type={}", e.getClass().getSimpleName());
        }
    }

    private synchronized void handle(int myEpoch, PostOutcome<Optional<BuildJob>> outcome, Throwable error) {
        if (myEpoch != epoch) {
            return;
        }
        running = false;
        try {
            if (error != null) {
                LOGGER.warn("Build job claim failed: type={}", error.getClass().getSimpleName());
            } else if (outcome instanceof PostOutcome.Success<Optional<BuildJob>> success) {
                success.data().ifPresent(this::accept);
            } else if (outcome instanceof PostOutcome.BusinessError<Optional<BuildJob>> rejected
                    && (rejected.status() == 401 || rejected.status() == 403)) {
                LOGGER.error("Build job poll stopped by authentication error: status={}. Fix the token and restart",
                        rejected.status());
                stop();
            }
        } catch (RuntimeException e) {
            LOGGER.warn("Build job handling failed: type={}", e.getClass().getSimpleName());
        }
    }

    private void accept(BuildJob job) {
        if (!job.isComplete()) {
            LOGGER.warn("Ignored incomplete build job: jobId={}", job.jobId());
            return;
        }
        PendingBuildQueue.OfferResult result = queue.offer(job);
        LOGGER.info("Claimed build job: jobId={}, storeId={}, result={}", job.jobId(), job.storeId(), result);
    }
}
