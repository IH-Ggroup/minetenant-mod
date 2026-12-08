package com.minetenant.minetenantserver.purchase;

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
import com.minetenant.minetenantserver.network.PurchaseResultCode;
import com.sun.net.httpserver.HttpServer;

/** JDK標準のHttpServerをHonoの代わりにして、購入POSTのheader・本文・status別の変換を確認する。 */
class HonoPurchaseServiceTest {

    private static final String TOKEN = "t".repeat(64);
    private static final UUID BUYER = UUID.fromString("7e780d76-3a6c-4c68-a88f-9c379ba38fef");
    private static final String REQUEST_ID = "74e4951d-b909-4a9f-9db2-b1555b750b4f";
    private static final String PRODUCT_ID = "product-toolbag";
    private static final String PURCHASE_JSON = """
            {"data":{"id":"transaction-1","requestId":"%s","productId":"%s","amount":3200,
            "status":"paid","createdAt":"2026-11-25T07:00:00.000000Z"}}
            """;

    private record Received(String method, String authorization, String playerUuid, String body,
            List<String> requestIds, List<String> commonHeader) {
    }

    private HttpServer server;
    private HonoApiClient client;
    private HonoPurchaseService service;
    private final List<Received> received = new CopyOnWriteArrayList<>();

    @BeforeEach
    void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.start();
        client = newClient(TOKEN, Duration.ofSeconds(2));
        service = new HonoPurchaseService(client);
    }

    @AfterEach
    void tearDown() {
        client.close();
        server.stop(0);
    }

    private HonoApiClient newClient(String token, Duration readTimeout) {
        HonoConfig config = new HonoConfig(URI.create("http://127.0.0.1:" + server.getAddress().getPort()),
                token, Duration.ofSeconds(2), readTimeout, Duration.ofSeconds(3));
        return new HonoApiClient(config, Map.of(), 4);
    }

    private void respond(int status, String body) {
        server.createContext(HonoPurchaseService.PURCHASES_PATH, ex -> {
            received.add(new Received(ex.getRequestMethod(), ex.getRequestHeaders().getFirst("Authorization"),
                    ex.getRequestHeaders().getFirst(HonoPurchaseService.PLAYER_UUID_HEADER),
                    new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8),
                    ex.getRequestHeaders().get("X-Request-Id"), ex.getRequestHeaders().get("X-Common")));
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            ex.sendResponseHeaders(status, bytes.length == 0 ? -1 : bytes.length);
            if (bytes.length > 0) {
                ex.getResponseBody().write(bytes);
            }
            ex.close();
        });
    }

    private PurchaseResultCode purchase() {
        return service.purchase(BUYER, REQUEST_ID, PRODUCT_ID).join().code();
    }

    private static String error(String code) {
        return "{\"message\":\"m\",\"code\":\"" + code + "\"}";
    }

    @Test
    void firstPurchaseSendsOnlyProductAndRequestIdWithPlayerHeader() {
        respond(201, PURCHASE_JSON.formatted(REQUEST_ID, PRODUCT_ID));

        assertEquals(PurchaseResultCode.ACCEPTED, purchase());

        Received r = received.get(0);
        assertEquals("POST", r.method());
        assertEquals("Bearer " + TOKEN, r.authorization());
        assertEquals(BUYER.toString(), r.playerUuid());
        assertEquals("{\"productId\":\"" + PRODUCT_ID + "\",\"requestId\":\"" + REQUEST_ID + "\"}", r.body());
    }

    @Test
    void replayedRequestReturnsAccepted() {
        respond(200, PURCHASE_JSON.formatted(REQUEST_ID, PRODUCT_ID));

        assertEquals(PurchaseResultCode.ACCEPTED, purchase());
    }

    @Test
    void successCarriesTransactionId() {
        respond(200, PURCHASE_JSON.formatted(REQUEST_ID, PRODUCT_ID));

        assertEquals("transaction-1", service.purchase(BUYER, REQUEST_ID, PRODUCT_ID).join().transactionId());
    }

    @Test
    void businessErrorsAreDistinguished() {
        Map<String, PurchaseResultCode> cases = Map.of(
                "409 MINECRAFT_ACCOUNT_NOT_LINKED", PurchaseResultCode.NOT_LINKED,
                "422 SELF_PURCHASE", PurchaseResultCode.SELF_PURCHASE,
                "409 OUT_OF_STOCK", PurchaseResultCode.SOLD_OUT,
                "404 PRODUCT_NOT_FOUND", PurchaseResultCode.NOT_FOUND,
                "409 REQUEST_ID_CONFLICT", PurchaseResultCode.REQUEST_ID_CONFLICT,
                "409 USER_STORE_NOT_READY", PurchaseResultCode.FAILED,
                "422 VALIDATION", PurchaseResultCode.INVALID_REQUEST,
                "403 FABRIC_FORBIDDEN", PurchaseResultCode.AUTH_FAILED,
                "503 FABRIC_AUTHENTICATION_UNAVAILABLE", PurchaseResultCode.AUTH_FAILED);

        for (Map.Entry<String, PurchaseResultCode> entry : cases.entrySet()) {
            String[] parts = entry.getKey().split(" ");
            // 同じpathを作り直すため、都度新しいServerとclientを使う
            server.stop(0);
            client.close();
            try {
                server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            } catch (IOException e) {
                throw new AssertionError(e);
            }
            server.start();
            client = newClient(TOKEN, Duration.ofSeconds(2));
            service = new HonoPurchaseService(client);
            respond(Integer.parseInt(parts[0]), error(parts[1]));

            assertEquals(entry.getValue(), purchase(), entry.getKey());
        }
    }

    @Test
    void authenticationFailureIsReported() {
        respond(401, error("FABRIC_AUTHENTICATION_FAILED"));

        assertEquals(PurchaseResultCode.AUTH_FAILED, purchase());
    }

    @Test
    void missingTokenIsNotSentAndReportedAsAuthFailure() {
        client.close();
        client = newClient("", Duration.ofSeconds(2));
        service = new HonoPurchaseService(client);
        respond(201, PURCHASE_JSON.formatted(REQUEST_ID, PRODUCT_ID));

        assertEquals(PurchaseResultCode.AUTH_FAILED, purchase());
        assertTrue(received.isEmpty());
    }

    @Test
    void serverErrorIsUnknown() {
        respond(500, error("INTERNAL"));

        assertEquals(PurchaseResultCode.UNKNOWN, purchase());
    }

    @Test
    void timeoutIsUnknown() {
        client.close();
        client = newClient(TOKEN, Duration.ofMillis(300));
        service = new HonoPurchaseService(client);
        server.createContext(HonoPurchaseService.PURCHASES_PATH, ex -> {
            try {
                Thread.sleep(1500);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
            ex.close();
        });

        assertEquals(PurchaseResultCode.UNKNOWN, purchase());
    }

    @Test
    void responseForAnotherPurchaseIsUnknown() {
        respond(201, PURCHASE_JSON.formatted("another-request-id", PRODUCT_ID));
        assertEquals(PurchaseResultCode.UNKNOWN, purchase());
    }

    @Test
    void responseForAnotherProductIsUnknown() {
        respond(201, PURCHASE_JSON.formatted(REQUEST_ID, "product-other"));
        assertEquals(PurchaseResultCode.UNKNOWN, purchase());
    }

    @Test
    void successWithBrokenBodyIsUnknown() {
        respond(201, "{\"data\":{\"id\":\"transaction-1\"}}");
        assertEquals(PurchaseResultCode.UNKNOWN, purchase());
    }

    @Test
    void unreachableServerIsUnavailable() {
        server.stop(0);

        assertEquals(PurchaseResultCode.UNAVAILABLE, purchase());
    }

    @Test
    void invalidInputIsRejectedWithoutSending() {
        respond(201, PURCHASE_JSON.formatted(REQUEST_ID, PRODUCT_ID));

        assertEquals(PurchaseResultCode.INVALID_REQUEST,
                service.purchase(BUYER, REQUEST_ID, "bad id/../").join().code());
        assertEquals(PurchaseResultCode.INVALID_REQUEST, service.purchase(null, REQUEST_ID, PRODUCT_ID).join().code());
        assertTrue(received.isEmpty());
    }

    @Test
    void concurrencyLimitIsReportedAsUnavailable() {
        client.close();
        HonoConfig config = new HonoConfig(URI.create("http://127.0.0.1:" + server.getAddress().getPort()),
                TOKEN, Duration.ofSeconds(2), Duration.ofSeconds(2), Duration.ofSeconds(3));
        client = new HonoApiClient(config, Map.of(), 0);
        service = new HonoPurchaseService(client);
        respond(201, PURCHASE_JSON.formatted(REQUEST_ID, PRODUCT_ID));

        assertEquals(PurchaseResultCode.UNAVAILABLE, purchase());
        assertTrue(received.isEmpty());
    }

    @Test
    void extraHeadersReplaceCommonOnesAndCannotOverrideReservedOnes() {
        client.close();
        HonoConfig config = new HonoConfig(URI.create("http://127.0.0.1:" + server.getAddress().getPort()),
                TOKEN, Duration.ofSeconds(2), Duration.ofSeconds(2), Duration.ofSeconds(3));
        client = new HonoApiClient(config, Map.of("X-Common", "from-common"), 4);
        respond(201, PURCHASE_JSON.formatted(REQUEST_ID, PRODUCT_ID));

        client.post(HonoPurchaseService.PURCHASES_PATH, REQUEST_ID,
                new PurchaseApiRequest(PRODUCT_ID, REQUEST_ID),
                Map.of("X-Common", "from-extra", "X-Request-Id", "evil", "Authorization", "Bearer evil"),
                PurchaseApiResult.class).join();

        Received r = received.get(0);
        assertEquals(List.of("from-extra"), r.commonHeader());
        assertEquals(List.of(REQUEST_ID), r.requestIds());
        assertEquals("Bearer " + TOKEN, r.authorization());
    }
}
