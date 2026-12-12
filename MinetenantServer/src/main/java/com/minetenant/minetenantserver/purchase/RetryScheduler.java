package com.minetenant.minetenantserver.purchase;

import java.time.Duration;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/** 指定した時間のあとに処理を実行する。テストでは実時間を待たない実装に差し替える。 */
@FunctionalInterface
interface RetryScheduler {

    /** 実行できない場合は RuntimeException を投げてよい。 */
    void schedule(Duration delay, Runnable task);

    static RetryScheduler of(ScheduledExecutorService executor) {
        return (delay, task) -> executor.schedule(task, delay.toMillis(), TimeUnit.MILLISECONDS);
    }
}
