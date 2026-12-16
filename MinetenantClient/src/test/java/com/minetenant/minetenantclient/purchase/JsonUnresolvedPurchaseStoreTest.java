package com.minetenant.minetenantclient.purchase;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.minetenant.minetenantclient.purchase.UnresolvedPurchaseStore.Unresolved;

class JsonUnresolvedPurchaseStoreTest {

    @TempDir
    Path dir;

    private Path file() {
        return this.dir.resolve("minetenantclient").resolve("pending-purchases.json");
    }

    @Test
    void missingFileHasNothing() {
        assertEquals(Optional.empty(), new JsonUnresolvedPurchaseStore(this.file()).load("a"));
    }

    @Test
    void savedOperationRoundTripsPerScope() {
        JsonUnresolvedPurchaseStore store = new JsonUnresolvedPurchaseStore(this.file());
        Unresolved first = new Unresolved("request-1", "p1", 10L);
        Unresolved second = new Unresolved("request-2", "p2", 20L);

        store.save("server-a|player-1", first);
        store.save("server-b|player-1", second);

        JsonUnresolvedPurchaseStore reopened = new JsonUnresolvedPurchaseStore(this.file());
        assertEquals(Optional.of(first), reopened.load("server-a|player-1"));
        assertEquals(Optional.of(second), reopened.load("server-b|player-1"));
        assertEquals(Optional.empty(), reopened.load("server-a|player-2"));
    }

    @Test
    void saveReplacesTheSameScopeAndClearRemovesOnlyThatScope() {
        JsonUnresolvedPurchaseStore store = new JsonUnresolvedPurchaseStore(this.file());
        store.save("a", new Unresolved("old", "p1", 1L));
        store.save("a", new Unresolved("new", "p1", 2L));
        store.save("b", new Unresolved("other", "p2", 3L));

        store.clear("a");

        assertEquals(Optional.empty(), store.load("a"));
        assertEquals(Optional.of(new Unresolved("other", "p2", 3L)), store.load("b"));
    }

    @Test
    void leavesNoTemporaryFileAndNoSecrets() throws IOException {
        JsonUnresolvedPurchaseStore store = new JsonUnresolvedPurchaseStore(this.file());
        store.save("a", new Unresolved("request-1", "p1", 1L));

        try (Stream<Path> files = Files.list(this.file().getParent())) {
            assertEquals(1, files.count());
        }
        assertFalse(Files.readString(this.file()).toLowerCase().contains("token"));
    }

    @Test
    void corruptFileIsSetAsideAndTreatedAsEmpty() throws IOException {
        Files.createDirectories(this.file().getParent());
        Files.writeString(this.file(), "{not json");

        assertEquals(Optional.empty(), new JsonUnresolvedPurchaseStore(this.file()).load("a"));

        assertFalse(Files.exists(this.file()));
        try (Stream<Path> files = Files.list(this.file().getParent())) {
            assertTrue(files.anyMatch(path -> path.getFileName().toString().contains(".corrupt-")));
        }
    }

    @Test
    void saveFailureDoesNotThrow() throws IOException {
        Path blocker = this.dir.resolve("blocker");
        Files.writeString(blocker, "x");

        new JsonUnresolvedPurchaseStore(blocker.resolve("pending.json")).save("a", new Unresolved("r", "p", 1L));
    }
}
