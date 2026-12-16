package com.minetenant.minetenantserver.config;

import java.net.URI;
import java.time.Duration;

/** Honoへの接続設定。tokenはtoString等に出さない。 */
public record HonoConfig(
        URI baseUrl,
        String serverToken,
        Duration connectTimeout,
        Duration readTimeout,
        Duration pollInterval,
        boolean buildJobPollEnabled) {

    /** 建築jobのpollを使わない場合の生成。 */
    public HonoConfig(URI baseUrl, String serverToken, Duration connectTimeout, Duration readTimeout,
            Duration pollInterval) {
        this(baseUrl, serverToken, connectTimeout, readTimeout, pollInterval, false);
    }

    public boolean hasToken() {
        return serverToken != null && !serverToken.isBlank();
    }

    @Override
    public String toString() {
        return "HonoConfig[baseUrl=" + baseUrl
                + ", serverToken=" + (hasToken() ? "****" : "(not set)")
                + ", connectTimeout=" + connectTimeout
                + ", readTimeout=" + readTimeout
                + ", pollInterval=" + pollInterval
                + ", buildJobPollEnabled=" + buildJobPollEnabled + "]";
    }
}
