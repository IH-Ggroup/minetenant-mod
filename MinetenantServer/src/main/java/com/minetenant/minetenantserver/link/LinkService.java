package com.minetenant.minetenantserver.link;

import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import com.minetenant.minetenantserver.network.LinkResultCode;

/**
 * 連携コードの照合。Honoへの通信を含むため非同期で結果を返す。
 * playerUuid は Server が接続中のplayerから取得した値で、Clientの申告ではない。
 */
public interface LinkService {

    /** 失敗は例外ではなく LinkResultCode で返す。Futureは例外完了させないこと。 */
    CompletableFuture<LinkResultCode> link(UUID playerUuid, String code);
}
