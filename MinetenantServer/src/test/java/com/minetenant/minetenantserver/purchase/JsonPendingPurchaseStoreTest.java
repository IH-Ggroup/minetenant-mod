package com.minetenant.minetenantserver.purchase;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class JsonPendingPurchaseStoreTest {

    private static final UUID BUYER = UUID.fromString("7e780d76-3a6c-4c68-a88f-9c379ba38fef");
    private static final String REQUEST_ID = "74e4951d-b909-4a9f-9db2-b1555b750b4f";

    @TempDir
    Path dir;

    private Path file() {
        return this.dir.resolve("data").resolve("minetenant").resolve("pending-purchases.json");
    }

    private List<Path> asideFiles() throws IOException {
        try (Stream<Path> files = Files.list(this.file().getParent())) {
            return files.filter(path -> path.getFileName().toString().contains(".corrupt-")).toList();
        }
    }

    @Test
    void missingFileLoadsAsEmpty() {
        assertEquals(List.of(), new JsonPendingPurchaseStore(this.file()).load());
    }

    @Test
    void savedOperationsRoundTripAndTheDirectoryIsCreated() {
        JsonPendingPurchaseStore store = new JsonPendingPurchaseStore(this.file());
        List<PendingPurchaseStore.Entry> entries = List.of(
                new PendingPurchaseStore.Entry(BUYER, REQUEST_ID, "product-toolbag", false, 1_700_000_000_000L),
                new PendingPurchaseStore.Entry(UUID.randomUUID(), "other-request", "p2", true, 5L));

        store.save(entries);

        assertEquals(entries, new JsonPendingPurchaseStore(this.file()).load());
    }

    @Test
    void savingReplacesTheFileAndLeavesNoTemporaryFile() throws IOException {
        JsonPendingPurchaseStore store = new JsonPendingPurchaseStore(this.file());
        store.save(List.of(new PendingPurchaseStore.Entry(BUYER, REQUEST_ID, "p1", false, 1L)));
        store.save(List.of());

        assertEquals(List.of(), store.load());
        try (Stream<Path> files = Files.list(this.file().getParent())) {
            assertEquals(List.of("pending-purchases.json"), files.map(p -> p.getFileName().toString()).toList());
        }
    }

    @Test
    void savedFileHasNoSecrets() throws IOException {
        JsonPendingPurchaseStore store = new JsonPendingPurchaseStore(this.file());
        store.save(List.of(new PendingPurchaseStore.Entry(BUYER, REQUEST_ID, "p1", false, 1L)));

        String text = Files.readString(this.file()).toLowerCase();
        assertFalse(text.contains("token"));
        assertFalse(text.contains("authorization"));
    }

    @Test
    void corruptFileIsSetAsideAndLoadsAsEmpty() throws IOException {
        Files.createDirectories(this.file().getParent());
        Files.writeString(this.file(), "{not json", StandardCharsets.UTF_8);

        assertEquals(List.of(), new JsonPendingPurchaseStore(this.file()).load());

        assertFalse(Files.exists(this.file()));
        List<Path> aside = this.asideFiles();
        assertEquals(1, aside.size());
        assertEquals("{not json", Files.readString(aside.get(0)));
    }

    @Test
    void invalidEntriesAreSkippedButTheOriginalIsKept() throws IOException {
        Files.createDirectories(this.file().getParent());
        Files.writeString(this.file(), """
                {"version":1,"operations":[
                  {"buyer":"%s","requestId":"%s","productId":"p1","rechecked":false,"createdAtMillis":1},
                  {"buyer":"not-a-uuid","requestId":"x","productId":"p1","rechecked":false,"createdAtMillis":1},
                  {"buyer":"%s","requestId":"","productId":"p1","rechecked":false,"createdAtMillis":1}
                ]}
                """.formatted(BUYER, REQUEST_ID, BUYER), StandardCharsets.UTF_8);

        List<PendingPurchaseStore.Entry> loaded = new JsonPendingPurchaseStore(this.file()).load();

        assertEquals(List.of(new PendingPurchaseStore.Entry(BUYER, REQUEST_ID, "p1", false, 1L)), loaded);
        assertTrue(Files.exists(this.file()));
        assertEquals(1, this.asideFiles().size());
    }

    @Test
    void saveFailureDoesNotThrow() throws IOException {
        // 親がファイルなのでディレクトリを作れない
        Path blocker = this.dir.resolve("blocker");
        Files.writeString(blocker, "x");

        new JsonPendingPurchaseStore(blocker.resolve("pending.json"))
                .save(List.of(new PendingPurchaseStore.Entry(BUYER, REQUEST_ID, "p1", false, 1L)));
    }
}
