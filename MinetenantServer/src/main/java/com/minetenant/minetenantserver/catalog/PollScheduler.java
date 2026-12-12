package com.minetenant.minetenantserver.catalog;

import java.time.Duration;

/** 定期実行の窓口。テストでは時間を手動で進めるfakeに差し替える。 */
public interface PollScheduler {

    /** taskをperiodごとに実行する(初回はperiod後)。返したRunnableを呼ぶと止まる。 */
    Runnable scheduleAtFixedRate(Runnable task, Duration period);
}
