package com.minetenant.minetenantserver.catalog;

import java.time.Duration;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * ProductPollerを一定間隔で動かす。start()で即時に1回pollし、その後intervalごとに繰り返す。
 * stop()の後にstart()すると再開できる。前回が未完了なら次回をskipするのはProductPoller側が担当する。
 */
public final class PollingLifecycle {

    private static final Logger LOGGER = LoggerFactory.getLogger("minetenantserver");

    private final ProductPoller poller;
    private final PollScheduler scheduler;
    private final Duration interval;
    private Runnable cancel;

    public PollingLifecycle(ProductPoller poller, PollScheduler scheduler, Duration interval) {
        this.poller = poller;
        this.scheduler = scheduler;
        this.interval = interval;
    }

    public synchronized void start() {
        if (this.cancel != null) {
            return;
        }

        this.poller.reopen();
        this.cancel = this.scheduler.scheduleAtFixedRate(this::safePoll, this.interval);
        safePoll();
    }

    public synchronized void stop() {
        if (this.cancel == null) {
            return;
        }

        this.cancel.run();
        this.cancel = null;
        this.poller.close();
    }

    /** 例外でscheduleAtFixedRateが止まらないよう、ここで受ける。 */
    private void safePoll() {
        try {
            this.poller.pollOnce();
        } catch (RuntimeException e) {
            LOGGER.warn("Product poll task failed: {}", e.getClass().getSimpleName());
        }
    }
}
