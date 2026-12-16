package com.minetenant.minetenantserver.catalog;

import java.time.Duration;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * 本番用のPollScheduler。schedule()ごとにdaemon threadを1本作り、返したRunnableを呼ぶとthreadごと終了する。
 * 停止後にもう一度scheduleできる(統合サーバーの再起動など)。
 */
public final class ExecutorPollScheduler implements PollScheduler {

    private final String threadName;

    public ExecutorPollScheduler() {
        this("minetenant-product-poll");
    }

    public ExecutorPollScheduler(String threadName) {
        this.threadName = threadName;
    }

    @Override
    public Runnable scheduleAtFixedRate(Runnable task, Duration period) {
        ScheduledExecutorService executor = Executors.newSingleThreadScheduledExecutor(runnable -> {
            Thread thread = new Thread(runnable, threadName);
            thread.setDaemon(true);
            return thread;
        });
        executor.scheduleAtFixedRate(task, period.toMillis(), period.toMillis(), TimeUnit.MILLISECONDS);
        return executor::shutdownNow;
    }
}
