package com.minetenant.minetenantserver.purchase;

import java.time.Duration;
import java.util.function.DoubleSupplier;

/**
 * 結果不明の購入を再確認する回数と間隔。数値は初期案で、設計の確認後に変えてよい。
 *
 * @param maxLookups  GET照会の最大回数。使い切ったら、同じ要求のPOSTを1回だけ再送する
 * @param baseDelay   最初の照会までの待ち時間。以降は2倍ずつ増える
 * @param maxDelay    待ち時間の上限(jitter前)
 * @param totalBudget 次の手順を始めてよい合計時間。超えたら新しい手順を始めず止まる
 * @param jitterRatio 待ち時間に足す揺らぎの最大割合(0以上)
 */
record RetryPolicy(int maxLookups, Duration baseDelay, Duration maxDelay, Duration totalBudget, double jitterRatio) {

    static final RetryPolicy DEFAULT =
            new RetryPolicy(3, Duration.ofSeconds(1), Duration.ofSeconds(8), Duration.ofSeconds(40), 0.2);

    /** attempt(1から数える)回目の照会の前に待つ時間。randomは0以上1未満。 */
    Duration delayBefore(int attempt, DoubleSupplier random) {
        long factor = 1L << Math.min(attempt - 1, 20);
        Duration delay = this.baseDelay.multipliedBy(factor);
        if (delay.compareTo(this.maxDelay) > 0) {
            delay = this.maxDelay;
        }
        long jitterMillis = (long) (delay.toMillis() * this.jitterRatio * random.getAsDouble());
        return delay.plusMillis(jitterMillis);
    }
}
