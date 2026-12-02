package com.minetenant.minetenantserver.catalog;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.minetenant.minetenantserver.config.HonoConfig;
import com.minetenant.minetenantserver.http.HonoApiClient;
import com.minetenant.minetenantserver.network.CatalogResultCode;
import com.sun.net.httpserver.HttpServer;

/** Backend契約(api.md)どおりに返すfake Honoで、店舗別一覧の取得と変換を確認する。 */
class HonoCatalogServiceTest {

    private static final String TOKEN = "secret-token";
    private static final String PATH_A = "/api/v1/minecraft/stores/store-a/products";
    private static final String PATH_B = "/api/v1/minecraft/stores/store-b/products";

    private HttpServer server;
    private HonoApiClient client;
    private HonoCatalogService service;
    private final List<String> requestedPaths = new CopyOnWriteArrayList<>();
    private final List<String> authorizations = new CopyOnWriteArrayList<>();

    @BeforeEach
    void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.start();
        client = newClient(TOKEN, Duration.ofSeconds(2));
        service = new HonoCatalogService(client);
    }

    private HonoApiClient newClient(String token, Duration readTimeout) {
        HonoConfig config = new HonoConfig(URI.create("http://127.0.0.1:" + server.getAddress().getPort()),
                token, Duration.ofSeconds(2), readTimeout, Duration.ofSeconds(3));
        return new HonoApiClient(config, Map.of(), 4);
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

    private static String item(String id, String storeId, String status) {
        return "{\"id\":\"" + id + "\",\"storeId\":\"" + storeId + "\",\"name\":\"Name " + id
                + "\",\"price\":3200,\"status\":\"" + status + "\"}";
    }

    private static String list(String... items) {
        return "{\"data\":[" + String.join(",", items) + "]}";
    }

    private CatalogResult fetch(String storeId) {
        return service.fetchProducts(storeId).join();
    }

    @Test
    void returnsOnlyRequestedStoreProducts() {
        respond(PATH_A, 200, list(item("a1", "store-a", "available"), item("a2", "store-a", "sold")));

        CatalogResult result = fetch("store-a");

        assertTrue(result.isSuccess());
        assertEquals(List.of(
                new ProductSummary("a1", "store-a", "Name a1", 3200, ProductStatus.AVAILABLE),
                new ProductSummary("a2", "store-a", "Name a2", 3200, ProductStatus.SOLD)), result.products());
        assertEquals(List.of(PATH_A), requestedPaths);
        assertEquals(List.of("Bearer " + TOKEN), authorizations);
    }

    @Test
    void emptyStoreIsSuccessWithEmptyList() {
        respond(PATH_A, 200, "{\"data\":[]}");

        CatalogResult result = fetch("store-a");

        assertTrue(result.isSuccess());
        assertEquals(List.of(), result.products());
    }

    @Test
    void unknownFieldsAreIgnored() {
        respond(PATH_A, 200, list(
                "{\"id\":\"a1\",\"storeId\":\"store-a\",\"name\":\"N\",\"price\":1,\"status\":\"available\","
                        + "\"sellerId\":\"user-x\"}"));

        assertEquals(1, fetch("store-a").products().size());
    }

    @Test
    void otherStoreProductInResponseIsRejectedAsWhole() {
        respond(PATH_A, 200, list(item("a1", "store-a", "available"), item("b1", "store-b", "available")));

        CatalogResult result = fetch("store-a");

        assertEquals(CatalogResultCode.UNKNOWN, result.code());
        assertEquals(List.of(), result.products());
    }

    @Test
    void contractViolationsAreUnknown() {
        respond(PATH_A, 200, list("{\"id\":\"a1\",\"storeId\":\"store-a\",\"name\":\"N\",\"price\":1,"
                + "\"status\":\"reserved\"}"));
        assertEquals(CatalogResultCode.UNKNOWN, fetch("store-a").code());

        respond(PATH_B, 200, list("{\"id\":\"b1\",\"storeId\":\"store-b\",\"name\":\"N\",\"status\":\"available\"}"));
        assertEquals(CatalogResultCode.UNKNOWN, fetch("store-b").code());
    }

    @Test
    void invalidJsonIsUnknown() {
        respond(PATH_A, 200, "not json");

        assertEquals(CatalogResultCode.UNKNOWN, fetch("store-a").code());
    }

    @Test
    void notFoundStoreIsDistinguished() {
        respond(PATH_A, 404, "{\"message\":\"m\"}");

        assertEquals(CatalogResultCode.STORE_NOT_FOUND, fetch("store-a").code());
    }

    @Test
    void unauthorizedIsDistinguished() {
        respond(PATH_A, 401, "{\"message\":\"m\"}");

        assertEquals(CatalogResultCode.UNAUTHORIZED, fetch("store-a").code());
    }

    @Test
    void forbiddenIsUnauthorized() {
        respond(PATH_A, 403, "{\"message\":\"m\",\"code\":\"FABRIC_FORBIDDEN\"}");

        assertEquals(CatalogResultCode.UNAUTHORIZED, fetch("store-a").code());
    }

    @Test
    void serverErrorIsDistinguished() {
        respond(PATH_A, 500, "{\"message\":\"m\"}");

        assertEquals(CatalogResultCode.SERVER_ERROR, fetch("store-a").code());
    }

    @Test
    void timeoutIsDistinguished() {
        server.createContext(PATH_A, ex -> {
            try {
                Thread.sleep(1500);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
            ex.close();
        });
        client.close();
        client = newClient(TOKEN, Duration.ofMillis(300));
        service = new HonoCatalogService(client);

        assertEquals(CatalogResultCode.TIMEOUT, fetch("store-a").code());
    }

    @Test
    void missingTokenIsUnauthorizedWithoutSending() {
        respond(PATH_A, 200, list(item("a1", "store-a", "available")));
        client.close();
        client = newClient("", Duration.ofSeconds(2));
        service = new HonoCatalogService(client);

        assertEquals(CatalogResultCode.UNAUTHORIZED, fetch("store-a").code());
        assertTrue(requestedPaths.isEmpty());
    }

    @Test
    void invalidStoreIdIsNotSent() {
        respond(PATH_A, 200, list());

        assertEquals(CatalogResultCode.INVALID_REQUEST, fetch("../x").code());
        assertEquals(CatalogResultCode.INVALID_REQUEST, fetch("a/b").code());
        assertEquals(CatalogResultCode.INVALID_REQUEST, fetch(null).code());
        assertTrue(requestedPaths.isEmpty());
    }

    @Test
    void concurrentRequestsDoNotMixResults() throws Exception {
        respond(PATH_A, 200, list(item("a1", "store-a", "available")));
        respond(PATH_B, 200, list(item("b1", "store-b", "sold")));

        var a = service.fetchProducts("store-a");
        var b = service.fetchProducts("store-b");

        assertEquals("a1", a.get().products().get(0).id());
        assertEquals("b1", b.get().products().get(0).id());
    }

    @Test
    void processorReturnsResultToSamePlayerOnly() {
        respond(PATH_A, 200, list(item("a1", "store-a", "available")));
        respond(PATH_B, 200, list());
        CatalogRequestProcessor processor = new CatalogRequestProcessor(service, id -> true);

        var forA = processor.process(UUID.randomUUID(), "store-a");
        var forB = processor.process(UUID.randomUUID(), "store-b");

        assertEquals(1, forA.join().products().size());
        assertEquals(0, forB.join().products().size());
    }
}
