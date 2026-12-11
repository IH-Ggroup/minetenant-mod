package com.minetenant.minetenantserver.link;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.minetenant.minetenantserver.http.ApiError;
import com.minetenant.minetenantserver.http.PostOutcome;
import com.minetenant.minetenantserver.network.LinkResultCode;

/** Honoの連携POSTの結果を LinkResultCode に変換する。例外は投げない。 */
final class LinkResultMapper {

    private static final Logger LOGGER = LoggerFactory.getLogger("minetenantserver");

    private LinkResultMapper() {
    }

    static LinkResultCode from(PostOutcome<LinkApiResponse> outcome) {
        return switch (outcome) {
            case PostOutcome.Success<LinkApiResponse> success -> {
                if (success.data() != null && success.data().isLinked()) {
                    yield LinkResultCode.SUCCESS;
                }
                // 成功statusでも契約外の応答は、連携できたか分からないので不明にする
                LOGGER.warn("Hono link response does not match the contract");
                yield LinkResultCode.UNKNOWN;
            }
            case PostOutcome.BusinessError<LinkApiResponse> error -> fromError(error.status(), error.code());
            case PostOutcome.NotSent<LinkApiResponse> notSent -> fromNotSent(notSent.reason());
            case PostOutcome.Unknown<LinkApiResponse> unknown -> LinkResultCode.UNKNOWN;
        };
    }

    private static LinkResultCode fromError(int status, String code) {
        if (status == 401 || status == 403) {
            return LinkResultCode.AUTH_FAILED;
        }
        if (code != null) {
            switch (code) {
                case "MINECRAFT_LINK_CODE_NOT_FOUND":
                    return LinkResultCode.CODE_REJECTED;
                case "MINECRAFT_LINK_CODE_EXPIRED":
                    return LinkResultCode.CODE_EXPIRED;
                case "MINECRAFT_LINK_CODE_USED":
                    return LinkResultCode.CODE_USED;
                case "MINECRAFT_ACCOUNT_ALREADY_LINKED":
                    return LinkResultCode.ACCOUNT_ALREADY_LINKED;
                case "MINECRAFT_UUID_ALREADY_LINKED":
                    return LinkResultCode.UUID_ALREADY_LINKED;
                default:
                    break;
            }
        }
        // 形式不正(422)はコードを受け付けられなかった扱い。それ以外の想定外は不明
        return status == 422 ? LinkResultCode.CODE_REJECTED : LinkResultCode.UNKNOWN;
    }

    private static LinkResultCode fromNotSent(ApiError.Kind reason) {
        return switch (reason) {
            case UNAUTHORIZED, FORBIDDEN, AUTH_UNAVAILABLE -> LinkResultCode.AUTH_FAILED;
            default -> LinkResultCode.UNKNOWN;
        };
    }
}
