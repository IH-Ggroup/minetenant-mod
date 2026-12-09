package com.minetenant.minetenantserver.catalog;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.minetenant.minetenantserver.config.HonoConfig;
import com.minetenant.minetenantserver.http.ApiError;
import com.minetenant.minetenantserver.http.ApiResult;
import com.minetenant.minetenantserver.http.HonoApiClient;
import com.sun.net.httpserver.HttpServer;

/** JDK標準のHttpServerをHonoの代わりにして、店舗別一覧の取得と変換を確認する。 */
class HonoProductFetcherTest {

    private static final String PATH = "/api/v1/minecraft/stores/store-a/products";

    private HttpServer server;
    private HonoApiClient client;
    private HonoProductFetcher fetcher;
    private final List<String> requestedPaths = new CopyOnWriteArrayList<>();
    private final List<String> authHeaders = new CopyOnWriteArrayList<>();

    @BeforeEach
    void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.start();
        HonoConfig config = new HonoConfig(URI.create("http://127.0.0.1:" + server.getAddress().getPort()),
                "secret-token", Duration.ofSeconds(2), Duration.ofSeconds(2), Duration.ofSeconds(3));
        client = new HonoApiClient(config, Map.of(), 4);
        fetcher = new HonoProductFetcher(client);
    }

    @AfterEach
    void tearDown() {
        client.close();
        server.stop(0);
    }

    private void respond(int status, String body) {
        server.createContext("/", ex -> {
            requestedPaths.add(ex.getRequestURI().getPath());
            authHeaders.add(String.valueOf(ex.getRequestHeaders().getFirst("Authorization")));
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            ex.sendResponseHeaders(status, bytes.length == 0 ? -1 : bytes.length);
            if (bytes.length > 0) {
                ex.getResponseBody().write(bytes);
            }
            ex.close();
        });
    }

    private static String item(String name, String price, String status) {
        return "{\"id\":\"p1\",\"storeId\":\"store-a\",\"name\":" + name + ",\"price\":" + price
                + ",\"status\":\"" + status + "\"}";
    }

    private static String data(String... items) {
        return "{\"data\":[" + String.join(",", items) + "]}";
    }

    private ApiResult<List<ProductSummary>> fetch(String storeId) {
        return fetcher.fetch(storeId).join();
    }

    private static ApiError.Kind failureKind(ApiResult<List<ProductSummary>> result) {
        return assertInstanceOf(ApiResult.Failure.class, result) instanceof ApiResult.Failure<?> f
                ? f.error().kind() : null;
    }

    @Test
    void requestsStorePathWithBearer() {
        respond(200, data());

        fetch("store-a");

        assertEquals(List.of(PATH), requestedPaths);
        assertEquals(List.of("Bearer secret-token"), authHeaders);
    }

    @Test
    void mapsAvailableAndSold() {
        respond(200, data(item("\"A\"", "100", "available"), item("\"B\"", "200", "sold"),
                item("\"C\"", "300", "weird")));

        List<ProductSummary> products = ((ApiResult.Success<List<ProductSummary>>) fetch("store-a")).data();

        assertEquals(List.of(ProductStatus.AVAILABLE, ProductStatus.SOLD, ProductStatus.SOLD),
                products.stream().map(ProductSummary::status).toList());
        assertEquals(new ProductSummary("p1", "store-a", "A", 100, ProductStatus.AVAILABLE), products.get(0));
    }

    @Test
    void emptyArrayIsSuccessWithNoItems() {
        respond(200, data());

        assertTrue(((ApiResult.Success<List<ProductSummary>>) fetch("store-a")).data().isEmpty());
    }

    @Test
    void status404IsNotFoundKind() {
        respond(404, "{\"message\":\"x\",\"code\":\"MINECRAFT_STORE_NOT_FOUND\"}");

        assertEquals(ApiError.Kind.NOT_FOUND, failureKind(fetch("store-a")));
    }

    @Test
    void status500IsServerErrorKind() {
        respond(500, "{}");

        assertEquals(ApiError.Kind.SERVER_ERROR, failureKind(fetch("store-a")));
    }

    @Test
    void invalidItemFailsWholeResponse() {
        for (String bad : List.of(item("\"A\"", "null", "available"), item("\"A\"", "-1", "available"),
                item("null", "100", "available"))) {
            respond(200, data(item("\"ok\"", "100", "available"), bad));
            assertEquals(ApiError.Kind.INVALID_JSON, failureKind(fetch("store-a")), bad);
            server.removeContext("/");
        }
    }

    @Test
    void invalidStoreIdIsNotSent() {
        respond(200, data());

        for (String id : new String[] { "../x", "", "a/b", "x".repeat(65), null }) {
            assertEquals(ApiError.Kind.INVALID_REQUEST, failureKind(fetch(id)));
        }
        assertTrue(requestedPaths.isEmpty());
    }

    @Test
    void responseStoreIdMismatchFailsWholeResponse() {
        respond(200, data("{\"id\":\"p1\",\"storeId\":\"store-other\",\"name\":\"A\",\"price\":1,\"status\":\"available\"}"));

        assertEquals(ApiError.Kind.INVALID_JSON, failureKind(fetch("store-a")));
    }

    @Test
    void unknownStatusIsSold() {
        respond(200, data(item("\"A\"", "1", "foo")));

        assertEquals(ProductStatus.SOLD,
                ((ApiResult.Success<List<ProductSummary>>) fetch("store-a")).data().get(0).status());
    }
}
