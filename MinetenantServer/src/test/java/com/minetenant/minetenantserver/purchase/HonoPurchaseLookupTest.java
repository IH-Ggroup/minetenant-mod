package com.minetenant.minetenantserver.purchase;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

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
import com.minetenant.minetenantserver.network.PurchaseResult;
import com.minetenant.minetenantserver.network.PurchaseResultCode;
import com.sun.net.httpserver.HttpServer;

/** JDK標準のHttpServerをHonoの代わりにして、結果照会のrequest・応答の変換を確認する。 */
class HonoPurchaseLookupTest {

    private static final String TOKEN = "t".repeat(64);
    private static final UUID BUYER = UUID.fromString("7e780d76-3a6c-4c68-a88f-9c379ba38fef");
    private static final String REQUEST_ID = "74e4951d-b909-4a9f-9db2-b1555b750b4f";
    private static final String PRODUCT_ID = "product-toolbag";
    private static final String PURCHASE_JSON = """
            {"data":{"id":"transaction-1","requestId":"%s","productId":"%s","amount":3200,
            "status":"paid","createdAt":"2026-11-25T07:00:00.000000Z"}}
            """;

    private record Received(String method, String path, String authorization, String playerUuid) {
    }

    private HttpServer server;
    private HonoApiClient client;
    private HonoPurchaseLookup lookup;
    private final List<Received> received = new CopyOnWriteArrayList<>();

    @BeforeEach
    void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.start();
        HonoConfig config = new HonoConfig(URI.create("http://127.0.0.1:" + server.getAddress().getPort()), TOKEN,
                Duration.ofSeconds(2), Duration.ofSeconds(2), Duration.ofSeconds(3));
        client = new HonoApiClient(config, Map.of(), 4);
        lookup = new HonoPurchaseLookup(client);
    }

    @AfterEach
    void tearDown() {
        client.close();
        server.stop(0);
    }

    private void respond(int status, String body) {
        server.createContext(HonoPurchaseLookup.LOOKUP_PATH, ex -> {
            received.add(new Received(ex.getRequestMethod(), ex.getRequestURI().getPath(),
                    ex.getRequestHeaders().getFirst("Authorization"),
                    ex.getRequestHeaders().getFirst(HonoPurchaseService.PLAYER_UUID_HEADER)));
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            ex.sendResponseHeaders(status, bytes.length == 0 ? -1 : bytes.length);
            if (bytes.length > 0) {
                ex.getResponseBody().write(bytes);
            }
            ex.close();
        });
    }

    private PurchaseLookup.Result run() {
        return lookup.lookup(BUYER, REQUEST_ID, PRODUCT_ID).join();
    }

    @Test
    void foundPurchaseSettlesAsAcceptedAndSendsGetWithAuthAndUuid() {
        respond(200, PURCHASE_JSON.formatted(REQUEST_ID, PRODUCT_ID));

        assertEquals(new PurchaseLookup.Settled(new PurchaseResult(PurchaseResultCode.ACCEPTED, "transaction-1")), run());
        assertEquals(List.of(new Received("GET", HonoPurchaseLookup.LOOKUP_PATH + REQUEST_ID,
                "Bearer " + TOKEN, BUYER.toString())), received);
    }

    @Test
    void responseForAnotherRequestOrProductIsNotAdopted() {
        respond(200, PURCHASE_JSON.formatted("00000000-0000-4000-8000-000000000000", PRODUCT_ID));
        assertInstanceOf(PurchaseLookup.Pending.class, run());
    }

    @Test
    void notFoundIsNotTreatedAsNoPurchase() {
        respond(404, "{\"message\":\"x\",\"code\":\"MINECRAFT_PURCHASE_RESULT_NOT_FOUND\"}");
        assertInstanceOf(PurchaseLookup.Pending.class, run());
    }

    @Test
    void serverErrorStaysPending() {
        respond(500, "");
        assertInstanceOf(PurchaseLookup.Pending.class, run());
    }

    @Test
    void authenticationFailureSettlesAsAuthFailed() {
        respond(401, "{\"message\":\"x\",\"code\":\"FABRIC_AUTHENTICATION_FAILED\"}");
        assertEquals(new PurchaseLookup.Settled(PurchaseResult.of(PurchaseResultCode.AUTH_FAILED)), run());
    }
}
