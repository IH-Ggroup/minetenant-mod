package com.minetenant.minetenantserver.buildjob;

/** 建築結果の受け口。ACKの保存と送信(#51)はここにつなぐ。 */
@FunctionalInterface
public interface BuildResultSink {

    void submit(BuildResult result);
}
