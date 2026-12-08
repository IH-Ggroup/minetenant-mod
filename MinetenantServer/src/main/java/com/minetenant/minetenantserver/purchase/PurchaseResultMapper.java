package com.minetenant.minetenantserver.purchase;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.minetenant.minetenantserver.http.ApiError;
import com.minetenant.minetenantserver.http.PostOutcome;
import com.minetenant.minetenantserver.network.PurchaseResult;
import com.minetenant.minetenantserver.network.PurchaseResultCode;

/** Honoの購入POSTの結果を PurchaseResultCode に変換する。例外は投げない。 */
final class PurchaseResultMapper {

    private static final Logger LOGGER = LoggerFactory.getLogger("minetenantserver");

    private PurchaseResultMapper() {
    }

    static PurchaseResult from(PostOutcome<PurchaseApiResult> outcome, String requestId, String productId) {
        return switch (outcome) {
            case PostOutcome.Success<PurchaseApiResult> success -> {
                if (success.data().matches(requestId, productId)) {
                    yield new PurchaseResult(PurchaseResultCode.ACCEPTED, success.data().id());
                }
                // 成功statusでも別の購入を指す応答は、処理済みか分からないため結果不明にする
                LOGGER.warn("Hono purchase response does not match the request");
                yield PurchaseResult.of(PurchaseResultCode.UNKNOWN);
            }
            case PostOutcome.BusinessError<PurchaseApiResult> error -> PurchaseResult
                    .of(fromError(error.status(), error.code()));
            case PostOutcome.NotSent<PurchaseApiResult> notSent -> PurchaseResult.of(fromNotSent(notSent.reason()));
            case PostOutcome.Unknown<PurchaseApiResult> unknown -> PurchaseResult.of(PurchaseResultCode.UNKNOWN);
        };
    }

    private static PurchaseResultCode fromError(int status, String code) {
        if (status == 401 || status == 403) {
            return PurchaseResultCode.AUTH_FAILED;
        }
        if (code != null) {
            switch (code) {
                case "MINECRAFT_ACCOUNT_NOT_LINKED":
                    return PurchaseResultCode.NOT_LINKED;
                case "SELF_PURCHASE":
                    return PurchaseResultCode.SELF_PURCHASE;
                case "OUT_OF_STOCK":
                    return PurchaseResultCode.SOLD_OUT;
                case "PRODUCT_NOT_FOUND":
                    return PurchaseResultCode.NOT_FOUND;
                case "REQUEST_ID_CONFLICT":
                    return PurchaseResultCode.REQUEST_ID_CONFLICT;
                default:
                    break;
            }
        }
        return status == 422 ? PurchaseResultCode.INVALID_REQUEST : PurchaseResultCode.FAILED;
    }

    private static PurchaseResultCode fromNotSent(ApiError.Kind reason) {
        return switch (reason) {
            case UNAUTHORIZED, FORBIDDEN, AUTH_UNAVAILABLE -> PurchaseResultCode.AUTH_FAILED;
            case INVALID_REQUEST -> PurchaseResultCode.FAILED;
            default -> PurchaseResultCode.UNAVAILABLE;
        };
    }
}
