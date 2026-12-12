package com.minetenant.minetenantserver.growth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.minetenant.minetenantserver.config.HonoConfig;
import com.minetenant.minetenantserver.http.HonoApiClient;
import com.sun.net.httpserver.HttpServer;

/** Backend契約(api.md)どおりに返すfake Honoで、店舗成長の取得と変換を確認する。 */
class HonoStoreGrowthServiceTest {

    private static final String PATH_A = "/api/v1/stores/store-a/growth";
    private static final String PATH_B = "/api/v1/stores/store-b/growth";

    private HttpServer server;
    private HonoApiClient client;
    private HonoStoreGrowthService service;
    private final List<String> requestedPaths = new CopyOnWriteArrayList<>();
    private final List<String> authorizations = new CopyOnWriteArrayList<>();

    @BeforeEach
    void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.start();
        useClient(newClient(Duration.ofSeconds(2)));
    }

    private HonoApiClient newClient(Duration readTimeout) {
        HonoConfig config = new HonoConfig(URI.create("http://127.0.0.1:" + server.getAddress().getPort()),
                "secret-token", Duration.ofSeconds(2), readTimeout, Duration.ofSeconds(3));
        return new HonoApiClient(config, Map.of(), 4);
    }

    private void useClient(HonoApiClient next) {
        if (client != null) {
            client.close();
        }
        client = next;
        service = new HonoStoreGrowthService(client);
    }

    @AfterEach
    void tearDown() {
        client.close();
        server.stop(0);
    }

    private void respond(String path, int status, String body) {
        server.createContext(path, ex -> {
            requestedPaths.add(ex.getRequestURI().getPath());
            authorizations.add(ex.getRequestHeaders().getFirst("Authorization"));
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            ex.sendResponseHeaders(status, bytes.length == 0 ? -1 : bytes.length);
            if (bytes.length > 0) {
                ex.getResponseBody().write(bytes);
            }
            ex.close();
        });
    }

    private static String growth(String storeId, int level, long points, long next, int percent, boolean isMax) {
        return "{\"data\":{\"storeId\":\"" + storeId + "\",\"level\":" + level + ",\"points\":" + points
                + ",\"nextLevelPoints\":" + next + ",\"levelProgressPercent\":" + percent
                + ",\"maxLevel\":5,\"isMaxLevel\":" + isMax + "}}";
    }

    private StoreGrowthApiResult fetch(String storeId) {
        return service.fetchGrowth(storeId).join();
    }

    @Test
    void level1とlevel2の値を取得できる() {
        respond(PATH_A, 200, growth("store-a", 1, 99, 1, 99, false));
        respond(PATH_B, 200, growth("store-b", 2, 100, 200, 0, false));

        StoreGrowthApiResult a = fetch("store-a");
        StoreGrowthApiResult b = fetch("store-b");

        assertTrue(a.isSuccess());
        assertEquals(new StoreGrowthSnapshot("store-a", 1, 99, 1, 99, 5, false), a.snapshot());
        assertEquals(new StoreGrowthSnapshot("store-b", 2, 100, 200, 0, 5, false), b.snapshot());
    }

    @Test
    void 公開GETなのでBearerを付けずに指定pathだけを呼ぶ() {
        respond(PATH_A, 200, growth("store-a", 1, 0, 100, 0, false));

        fetch("store-a");

        assertEquals(List.of(PATH_A), requestedPaths);
        assertEquals(1, authorizations.size());
        assertNull(authorizations.get(0));
    }

    @Test
    void 店舗なしの404はSTORE_NOT_FOUNDにする() {
        respond(PATH_A, 404, "{\"message\":\"m\"}");

        assertEquals(StoreGrowthApiResult.Code.STORE_NOT_FOUND, fetch("store-a").code());
    }

    @Test
    void 状態500はSERVER_ERRORにしてFutureは例外にならない() {
        respond(PATH_A, 500, "{\"message\":\"m\"}");

        CompletableFuture<StoreGrowthApiResult> future = service.fetchGrowth("store-a");

        assertEquals(StoreGrowthApiResult.Code.SERVER_ERROR, future.join().code());
        assertFalse(future.isCompletedExceptionally());
    }

    @Test
    void timeoutはTIMEOUTにして呼び出し元をブロックしない() throws Exception {
        CountDownLatch release = new CountDownLatch(1);
        server.createContext(PATH_A, ex -> {
            try {
                release.await(3, TimeUnit.SECONDS);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
            ex.close();
        });
        useClient(newClient(Duration.ofMillis(300)));

        long start = System.nanoTime();
        CompletableFuture<StoreGrowthApiResult> future = service.fetchGrowth("store-a");
        long returnedMillis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);

        // 呼び出しは応答を待たずに返り、timeout後にTIMEOUTで完了する
        assertTrue(returnedMillis < 200, "fetchGrowth blocked for " + returnedMillis + "ms");
        assertFalse(future.isDone());
        assertEquals(StoreGrowthApiResult.Code.TIMEOUT, future.get(3, TimeUnit.SECONDS).code());
        release.countDown();
    }

    @Test
    void 接続できないときはUNKNOWNにする() {
        server.stop(0);

        assertEquals(StoreGrowthApiResult.Code.UNKNOWN, fetch("store-a").code());
    }

    @Test
    void 契約外の応答はUNKNOWNにする() {
        respond(PATH_A, 200, growth("store-other", 1, 0, 100, 0, false));
        respond(PATH_B, 200, "not json");

        assertEquals(StoreGrowthApiResult.Code.UNKNOWN, fetch("store-a").code());
        assertEquals(StoreGrowthApiResult.Code.UNKNOWN, fetch("store-b").code());
    }

    @Test
    void 不正なstoreIdは送信しない() {
        respond(PATH_A, 200, growth("store-a", 1, 0, 100, 0, false));

        assertEquals(StoreGrowthApiResult.Code.INVALID_REQUEST, fetch("../x").code());
        assertEquals(StoreGrowthApiResult.Code.INVALID_REQUEST, fetch("a/b").code());
        assertEquals(StoreGrowthApiResult.Code.INVALID_REQUEST, fetch(null).code());
        assertTrue(requestedPaths.isEmpty());
    }
}
