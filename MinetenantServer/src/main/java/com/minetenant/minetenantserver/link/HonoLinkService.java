package com.minetenant.minetenantserver.link;

import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import com.minetenant.minetenantserver.http.HonoApiClient;
import com.minetenant.minetenantserver.network.LinkResultCode;

/**
 * Honoの `POST /api/v1/minecraft/links/consume` で連携コードを消費する。
 * UUIDはServerが接続中playerから取得した値を使う。Server tokenはHonoApiClientが付け、ここでは扱わない。
 * 連携コードは一度しか使えないため、結果不明でも自動再送しない。
 * 契約: minetenant-backend の docs/api.md「WebアカウントとMinecraft UUIDの連携」(develop f2402cf で確認)。
 */
public class HonoLinkService implements LinkService {

    static final String CONSUME_PATH = "/api/v1/minecraft/links/consume";

    private final HonoApiClient client;

    public HonoLinkService(HonoApiClient client) {
        this.client = client;
    }

    @Override
    public CompletableFuture<LinkResultCode> link(UUID playerUuid, String code) {
        if (playerUuid == null || code == null) {
            return CompletableFuture.completedFuture(LinkResultCode.CODE_REJECTED);
        }

        // UUIDは契約どおりlowercase hyphen形式(UUID#toString)。requestIdは通信の追跡用で、連携の冪等性には使わない
        return this.client.post(CONSUME_PATH, UUID.randomUUID().toString(),
                        new LinkApiRequest(code, playerUuid.toString()), LinkApiResponse.class)
                .thenApply(LinkResultMapper::from);
    }
}
