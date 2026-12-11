package com.minetenant.minetenantserver.link;

import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.minetenant.minetenantserver.network.LinkResultCode;

/**
 * 受け取った連携コードを検証して LinkService に渡す。Minecraftのクラスには依存しない。
 * 不正な入力や例外でも落とさず、必ず結果で完了するFutureを返す。
 */
public class LinkRequestProcessor {

    private static final Logger LOGGER = LoggerFactory.getLogger("minetenantserver");

    /** Client側の上限と同じ値。packetの復号側でも制限しているが、ここでも守る。 */
    public static final int MAX_CODE_LENGTH = 64;

    private final LinkService service;

    public LinkRequestProcessor(LinkService service) {
        this.service = service;
    }

    /**
     * @param playerUuid Serverが接続中のplayerから取得したUUID
     * @param code       Clientから届いた連携コード
     */
    public CompletableFuture<LinkResultCode> process(UUID playerUuid, String code) {
        if (playerUuid == null || !isValidFormat(code)) {
            return CompletableFuture.completedFuture(LinkResultCode.CODE_REJECTED);
        }

        CompletableFuture<LinkResultCode> result;
        try {
            result = this.service.link(playerUuid, code);
        } catch (RuntimeException e) {
            LOGGER.error("Link service failed", e);
            return CompletableFuture.completedFuture(LinkResultCode.UNKNOWN);
        }

        if (result == null) {
            return CompletableFuture.completedFuture(LinkResultCode.UNKNOWN);
        }

        return result.handle((value, error) -> {
            if (error != null) {
                LOGGER.error("Link service failed", error);
                return LinkResultCode.UNKNOWN;
            }
            return value == null ? LinkResultCode.UNKNOWN : value;
        });
    }

    private static boolean isValidFormat(String code) {
        if (code == null || code.isEmpty() || code.length() > MAX_CODE_LENGTH) {
            return false;
        }

        return code.chars().noneMatch(c -> Character.isWhitespace(c) || Character.isISOControl(c));
    }
}
