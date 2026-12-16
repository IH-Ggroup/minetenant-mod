package com.minetenant.minetenantserver.catalog;

import java.util.ArrayList;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.minetenant.minetenantserver.http.ApiError;
import com.minetenant.minetenantserver.http.ApiResult;
import com.minetenant.minetenantserver.network.CatalogResultCode;

/** Honoの呼び出し結果を CatalogResult に変換する。Hono実装の CatalogService から使う。 */
public final class CatalogResultMapper {

    private static final Logger LOGGER = LoggerFactory.getLogger("minetenantserver");

    private CatalogResultMapper() {
    }

    public static CatalogResult from(ApiResult<List<ProductSummary>> result) {
        if (result instanceof ApiResult.Success<List<ProductSummary>> success) {
            return CatalogResult.success(success.data());
        }

        return CatalogResult.failure(codeOf(((ApiResult.Failure<List<ProductSummary>>) result).error()));
    }

    /**
     * Honoの店舗別一覧の結果を変換する。要求したstoreId以外の商品や契約外の項目が1件でもあれば、
     * 別店舗の商品を混ぜないよう、全体を UNKNOWN にする。
     */
    static CatalogResult fromHono(String storeId, ApiResult<List<HonoProductSummary>> result) {
        if (result instanceof ApiResult.Failure<List<HonoProductSummary>> failure) {
            return CatalogResult.failure(codeOf(failure.error()));
        }

        List<HonoProductSummary> items = ((ApiResult.Success<List<HonoProductSummary>>) result).data();
        List<ProductSummary> products = new ArrayList<>();
        for (HonoProductSummary item : items) {
            ProductSummary product = toSummary(storeId, item);
            if (product == null) {
                LOGGER.warn("Hono catalog response does not match the contract");
                return CatalogResult.failure(CatalogResultCode.UNKNOWN);
            }
            products.add(product);
        }

        return CatalogResult.success(products);
    }

    private static ProductSummary toSummary(String storeId, HonoProductSummary item) {
        if (item == null || item.price() == null || !storeId.equals(item.storeId())) {
            return null;
        }

        ProductStatus status = "available".equals(item.status()) ? ProductStatus.AVAILABLE
                : "sold".equals(item.status()) ? ProductStatus.SOLD : null;
        if (status == null) {
            return null;
        }

        try {
            return new ProductSummary(item.id(), item.storeId(), item.name(), item.price(), status);
        } catch (RuntimeException e) {
            return null;
        }
    }

    static CatalogResultCode codeOf(ApiError error) {
        return switch (error.kind()) {
            case UNAUTHORIZED, FORBIDDEN, AUTH_UNAVAILABLE -> CatalogResultCode.UNAUTHORIZED;
            case NOT_FOUND -> CatalogResultCode.STORE_NOT_FOUND;
            case SERVER_ERROR -> CatalogResultCode.SERVER_ERROR;
            case TIMEOUT -> CatalogResultCode.TIMEOUT;
            default -> CatalogResultCode.UNKNOWN;
        };
    }
}
