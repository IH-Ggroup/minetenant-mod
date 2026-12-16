package com.minetenant.minetenantserver.catalog;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;

class ExecutorPollSchedulerTest {

    private static long pollThreads() {
        return Thread.getAllStackTraces().keySet().stream()
                .filter(t -> t.getName().equals("minetenant-product-poll") && t.isAlive()).count();
    }

    @Test
    void cancelTerminatesTheThread() throws Exception {
        ExecutorPollScheduler scheduler = new ExecutorPollScheduler();
        long before = pollThreads();
        CountDownLatch ticks = new CountDownLatch(1);

        Runnable cancel = scheduler.scheduleAtFixedRate(ticks::countDown, Duration.ofMillis(10));
        assertTrue(ticks.await(2, TimeUnit.SECONDS));
        cancel.run();

        long deadline = System.currentTimeMillis() + 2000;
        while (pollThreads() > before && System.currentTimeMillis() < deadline) {
            Thread.sleep(20);
        }
        assertEquals(before, pollThreads());
    }

    @Test
    void canScheduleAgainAfterCancel() throws Exception {
        ExecutorPollScheduler scheduler = new ExecutorPollScheduler();
        scheduler.scheduleAtFixedRate(() -> { }, Duration.ofMillis(10)).run();

        CountDownLatch ticks = new CountDownLatch(1);
        Runnable cancel = scheduler.scheduleAtFixedRate(ticks::countDown, Duration.ofMillis(10));

        assertTrue(ticks.await(2, TimeUnit.SECONDS));
        cancel.run();
    }
}
