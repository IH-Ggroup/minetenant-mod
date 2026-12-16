package com.minetenant.minetenantserver.link;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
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
import com.minetenant.minetenantserver.network.LinkResultCode;
import com.sun.net.httpserver.HttpServer;

/** Backend契約(api.md)どおりに返すfake Honoで、status・codeごとの変換を確認する。 */
class HonoLinkServiceTest {

    private static final UUID PLAYER = UUID.fromString("7e780d76-3a6c-4c68-a88f-9c379ba38fef");
    private static final String TOKEN = "secret-token";
    private static final String LINKED = "{\"data\":{\"status\":\"linked\"}}";

    private HttpServer server;
    private HonoApiClient client;
    private HonoLinkService service;
    private final List<String> methods = new CopyOnWriteArrayList<>();
    private final List<String> paths = new CopyOnWriteArrayList<>();
    private final List<String> bodies = new CopyOnWriteArrayList<>();
    private final List<String> authorizations = new CopyOnWriteArrayList<>();

    @BeforeEach
    void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.start();
        client = newClient(TOKEN, Duration.ofSeconds(2));
        service = new HonoLinkService(client);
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

    private void respond(int status, String body) {
        server.createContext(HonoLinkService.CONSUME_PATH, ex -> {
            methods.add(ex.getRequestMethod());
            paths.add(ex.getRequestURI().getPath());
            authorizations.add(ex.getRequestHeaders().getFirst("Authorization"));
            bodies.add(new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            ex.sendResponseHeaders(status, bytes.length == 0 ? -1 : bytes.length);
            if (bytes.length > 0) {
                ex.getResponseBody().write(bytes);
            }
            ex.close();
        });
    }

    private static String error(String code) {
        return "{\"message\":\"m\",\"code\":\"" + code + "\"}";
    }

    private LinkResultCode link() {
        return service.link(PLAYER, "7KMQ-3RWP-A9TX").join();
    }

    @Test
    void validCodeLinks() {
        respond(201, LINKED);

        assertEquals(LinkResultCode.SUCCESS, link());
    }

    @Test
    void sendsContractRequest() {
        respond(201, LINKED);

        link();

        assertEquals(List.of("POST"), methods);
        assertEquals(List.of("/api/v1/minecraft/links/consume"), paths);
        assertEquals(List.of("Bearer " + TOKEN), authorizations);
        assertEquals(List.of("{\"code\":\"7KMQ-3RWP-A9TX\",\"minecraftUuid\":\"" + PLAYER + "\"}"), bodies);
    }

    @Test
    void notFoundCodeIsRejected() {
        respond(404, error("MINECRAFT_LINK_CODE_NOT_FOUND"));

        assertEquals(LinkResultCode.CODE_REJECTED, link());
    }

    @Test
    void expiredCodeIsDistinguished() {
        respond(410, error("MINECRAFT_LINK_CODE_EXPIRED"));

        assertEquals(LinkResultCode.CODE_EXPIRED, link());
    }

    @Test
    void usedCodeIsDistinguished() {
        respond(409, error("MINECRAFT_LINK_CODE_USED"));

        assertEquals(LinkResultCode.CODE_USED, link());
    }

    @Test
    void alreadyLinkedAccountIsDistinguished() {
        respond(409, error("MINECRAFT_ACCOUNT_ALREADY_LINKED"));

        assertEquals(LinkResultCode.ACCOUNT_ALREADY_LINKED, link());
    }

    @Test
    void alreadyLinkedUuidIsDistinguished() {
        respond(409, error("MINECRAFT_UUID_ALREADY_LINKED"));

        assertEquals(LinkResultCode.UUID_ALREADY_LINKED, link());
    }

    @Test
    void invalidFormatIsRejected() {
        respond(422, "{\"message\":\"m\",\"errors\":{\"code\":[\"invalid\"]}}");

        assertEquals(LinkResultCode.CODE_REJECTED, link());
    }

    @Test
    void unauthorizedIsAuthFailed() {
        respond(401, "{\"message\":\"m\"}");

        assertEquals(LinkResultCode.AUTH_FAILED, link());
    }

    @Test
    void forbiddenIsAuthFailed() {
        respond(403, error("FABRIC_FORBIDDEN"));

        assertEquals(LinkResultCode.AUTH_FAILED, link());
    }

    @Test
    void missingTokenIsAuthFailedWithoutSending() {
        respond(201, LINKED);
        client.close();
        client = newClient("", Duration.ofSeconds(2));
        service = new HonoLinkService(client);

        assertEquals(LinkResultCode.AUTH_FAILED, link());
        assertTrue(paths.isEmpty());
    }

    @Test
    void serverErrorIsUnknown() {
        respond(500, "{\"message\":\"m\"}");

        assertEquals(LinkResultCode.UNKNOWN, link());
    }

    @Test
    void unexpectedBodyOnSuccessIsUnknown() {
        respond(201, "{\"data\":{\"status\":\"pending\"}}");

        assertEquals(LinkResultCode.UNKNOWN, link());
    }

    @Test
    void invalidJsonOnSuccessIsUnknown() {
        respond(201, "not json");

        assertEquals(LinkResultCode.UNKNOWN, link());
    }

    @Test
    void unknownCodeOnConflictIsUnknown() {
        respond(409, error("SOMETHING_NEW"));

        assertEquals(LinkResultCode.UNKNOWN, link());
    }

    @Test
    void timeoutIsUnknown() {
        server.createContext(HonoLinkService.CONSUME_PATH, ex -> {
            try {
                Thread.sleep(1500);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
            ex.close();
        });
        client.close();
        client = newClient(TOKEN, Duration.ofMillis(300));
        service = new HonoLinkService(client);

        assertEquals(LinkResultCode.UNKNOWN, link());
    }

    @Test
    void connectionFailureIsUnknown() {
        client.close();
        server.stop(0);
        client = newClient(TOKEN, Duration.ofSeconds(1));
        service = new HonoLinkService(client);

        assertEquals(LinkResultCode.UNKNOWN, link());
    }

    @Test
    void concurrentRequestsDoNotMixResults() throws Exception {
        server.createContext(HonoLinkService.CONSUME_PATH, ex -> {
            String body = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            boolean first = body.contains("AAAA");
            byte[] bytes = (first ? LINKED : error("MINECRAFT_LINK_CODE_USED")).getBytes(StandardCharsets.UTF_8);
            ex.sendResponseHeaders(first ? 201 : 409, bytes.length);
            ex.getResponseBody().write(bytes);
            ex.close();
        });

        var a = service.link(PLAYER, "AAAA");
        var b = service.link(UUID.randomUUID(), "BBBB");

        assertEquals(LinkResultCode.SUCCESS, a.get());
        assertEquals(LinkResultCode.CODE_USED, b.get());
    }

    @Test
    void nullArgumentsAreRejected() {
        assertEquals(LinkResultCode.CODE_REJECTED, service.link(null, "ABC").join());
        assertEquals(LinkResultCode.CODE_REJECTED, service.link(PLAYER, null).join());
    }

    @Test
    void requestToStringHidesSecrets() {
        String text = new LinkApiRequest("7KMQ-3RWP-A9TX", PLAYER.toString()).toString();

        assertFalse(text.contains("7KMQ"));
        assertFalse(text.contains(PLAYER.toString()));
    }
}
