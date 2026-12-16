package com.minetenant.minetenantclient.purchase;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

import com.google.gson.Gson;
import com.google.gson.JsonParseException;
import com.minetenant.minetenantclient.Reference;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 結果不明の購入操作を、1つのJSONファイルにscopeごとに保存する。書き込みは一時ファイルを作ってから置き換える(原子的)。
 * 壊れたファイルは破棄せず、別名で退避してから空として扱う。
 */
public final class JsonUnresolvedPurchaseStore implements UnresolvedPurchaseStore {

    private static final Logger LOGGER = LoggerFactory.getLogger(Reference.MOD_ID);
    private static final Gson GSON = new Gson();
    private static final int VERSION = 1;

    private record StoredEntry(String requestId, String productId, long createdAtMillis) {
    }

    private record StoredFile(int version, Map<String, StoredEntry> operations) {
    }

    private final Path file;

    public JsonUnresolvedPurchaseStore(Path file) {
        this.file = file;
    }

    @Override
    public synchronized Optional<Unresolved> load(String scope) {
        StoredEntry entry = this.read().get(scope);
        if (entry == null || entry.requestId() == null || entry.requestId().isBlank() || entry.productId() == null
                || entry.productId().isBlank()) {
            return Optional.empty();
        }
        return Optional.of(new Unresolved(entry.requestId(), entry.productId(), entry.createdAtMillis()));
    }

    @Override
    public synchronized void save(String scope, Unresolved operation) {
        Map<String, StoredEntry> all = this.read();
        all.put(scope, new StoredEntry(operation.requestId(), operation.productId(), operation.createdAtMillis()));
        this.write(all);
    }

    @Override
    public synchronized void clear(String scope) {
        Map<String, StoredEntry> all = this.read();
        if (all.remove(scope) != null) {
            this.write(all);
        }
    }

    private Map<String, StoredEntry> read() {
        Map<String, StoredEntry> all = new LinkedHashMap<>();
        if (!Files.exists(this.file)) {
            return all;
        }

        try {
            StoredFile stored = GSON.fromJson(Files.readString(this.file, StandardCharsets.UTF_8), StoredFile.class);
            if (stored == null || stored.operations() == null) {
                throw new IllegalStateException("no operations");
            }
            all.putAll(stored.operations());
        } catch (IOException | JsonParseException | IllegalStateException e) {
            // 読めない・壊れている。破棄せず退避する
            LOGGER.error("Unresolved purchase file is unreadable and was set aside: {}", this.file.getFileName(), e);
            try {
                Files.move(this.file,
                        this.file.resolveSibling(this.file.getFileName() + ".corrupt-" + System.currentTimeMillis()));
            } catch (IOException moveError) {
                LOGGER.error("Failed to set aside the unresolved purchase file", moveError);
            }
            all.clear();
        }
        return all;
    }

    private void write(Map<String, StoredEntry> all) {
        String json = GSON.toJson(new StoredFile(VERSION, all));
        try {
            Path parent = this.file.toAbsolutePath().getParent();
            Files.createDirectories(parent);
            Path temporary = parent.resolve(this.file.getFileName() + ".tmp");
            Files.writeString(temporary, json, StandardCharsets.UTF_8);
            try {
                Files.move(temporary, this.file, StandardCopyOption.REPLACE_EXISTING,
                        StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(temporary, this.file, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException | RuntimeException e) {
            LOGGER.error("Failed to save unresolved purchase: {}", this.file.getFileName(), e);
        }
    }
}
