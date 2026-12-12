package com.minetenant.minetenantserver.growth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;

/** Clientから届いた要求の検証と、サービス異常時でも落とさず結果を返すことを確認する。 */
class StoreGrowthRequestProcessorTest {

    private static final StoreGrowthSnapshot SNAPSHOT = new StoreGrowthSnapshot("store-a", 2, 150, 150, 16, 5, false);

    private final UUID player = UUID.randomUUID();

    private static StoreGrowthRequestProcessor processor(StoreGrowthService service) {
        return new StoreGrowthRequestProcessor(service, id -> true);
    }

    @Test
    void 登録済み店舗の成長値をそのまま返す() {
        StoreGrowthApiResult ok = StoreGrowthApiResult.success(SNAPSHOT);

        StoreGrowthApiResult result = processor(id -> CompletableFuture.completedFuture(ok))
                .process(player, "store-a").join();

        assertSame(ok, result);
    }

    @Test
    void 不正な入力と未登録店舗はHonoへ問い合わせない() {
        AtomicInteger calls = new AtomicInteger();
        StoreGrowthService service = id -> {
            calls.incrementAndGet();
            return CompletableFuture.completedFuture(StoreGrowthApiResult.success(SNAPSHOT));
        };
        StoreGrowthRequestProcessor onlyA = new StoreGrowthRequestProcessor(service, "store-a"::equals);

        assertEquals(StoreGrowthApiResult.Code.INVALID_REQUEST, onlyA.process(null, "store-a").join().code());
        assertEquals(StoreGrowthApiResult.Code.INVALID_REQUEST, onlyA.process(player, null).join().code());
        assertEquals(StoreGrowthApiResult.Code.INVALID_REQUEST, onlyA.process(player, "../x").join().code());
        assertEquals(StoreGrowthApiResult.Code.INVALID_REQUEST, onlyA.process(player, "store-b").join().code());
        assertEquals(0, calls.get());
    }

    @Test
    void 登録確認が例外でも未登録として扱う() {
        StoreGrowthRequestProcessor broken = new StoreGrowthRequestProcessor(
                id -> CompletableFuture.completedFuture(StoreGrowthApiResult.success(SNAPSHOT)),
                id -> { throw new IllegalStateException("boom"); });

        assertEquals(StoreGrowthApiResult.Code.INVALID_REQUEST, broken.process(player, "store-a").join().code());
    }

    @Test
    void サービスの例外やnullでもUNKNOWNを返す() {
        assertEquals(StoreGrowthApiResult.Code.UNKNOWN,
                processor(id -> { throw new IllegalStateException("boom"); }).process(player, "store-a").join().code());
        assertEquals(StoreGrowthApiResult.Code.UNKNOWN,
                processor(id -> null).process(player, "store-a").join().code());
        assertEquals(StoreGrowthApiResult.Code.UNKNOWN,
                processor(id -> CompletableFuture.completedFuture(null)).process(player, "store-a").join().code());
        assertEquals(StoreGrowthApiResult.Code.UNKNOWN,
                processor(id -> CompletableFuture.<StoreGrowthApiResult>failedFuture(new RuntimeException("boom")))
                        .process(player, "store-a").join().code());
    }

    @Test
    void 失敗の結果はそのまま返す() {
        StoreGrowthApiResult timeout = StoreGrowthApiResult.failure(StoreGrowthApiResult.Code.TIMEOUT);

        assertTrue(processor(id -> CompletableFuture.completedFuture(timeout)).process(player, "store-a").join()
                .code() == StoreGrowthApiResult.Code.TIMEOUT);
    }
}
