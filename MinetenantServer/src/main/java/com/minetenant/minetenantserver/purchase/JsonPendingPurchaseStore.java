package com.minetenant.minetenantserver.purchase;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.google.gson.Gson;
import com.google.gson.JsonParseException;
import com.minetenant.minetenantserver.catalog.ProductDetailRequestProcessor;

/**
 * 未解決の購入操作をJSONファイルに保存する。書き込みは一時ファイルを作ってから置き換える(原子的)。
 * 壊れたファイルは破棄せず、別名で退避してから空として起動する。
 */
final class JsonPendingPurchaseStore implements PendingPurchaseStore {

    private static final Logger LOGGER = LoggerFactory.getLogger("minetenantserver");
    private static final Gson GSON = new Gson();
    private static final int VERSION = 1;
    private static final int MAX_REQUEST_ID_LENGTH = 64;

    private record StoredEntry(String buyer, String requestId, String productId, boolean rechecked,
            long createdAtMillis) {
    }

    private record StoredFile(int version, List<StoredEntry> operations) {
    }

    private final Path file;

    JsonPendingPurchaseStore(Path file) {
        this.file = file;
    }

    @Override
    public List<Entry> load() {
        if (!Files.exists(this.file)) {
            return List.of();
        }

        StoredFile stored;
        try {
            stored = GSON.fromJson(Files.readString(this.file, StandardCharsets.UTF_8), StoredFile.class);
        } catch (IOException | JsonParseException | IllegalStateException e) {
            // 読めない・壊れている。破棄せず退避する
            LOGGER.error("Pending purchase file is unreadable and was set aside: {}", this.file.getFileName(), e);
            this.setAside(true);
            return List.of();
        }

        if (stored == null || stored.operations() == null) {
            LOGGER.error("Pending purchase file has no operations and was set aside: {}", this.file.getFileName());
            this.setAside(true);
            return List.of();
        }

        List<Entry> entries = new ArrayList<>();
        int invalid = 0;
        for (StoredEntry raw : stored.operations()) {
            Entry entry = toEntry(raw);
            if (entry == null) {
                invalid++;
            } else {
                entries.add(entry);
            }
        }

        if (invalid > 0) {
            // 読めなかった操作を失わないよう、元のファイルを残してから続ける
            LOGGER.error("Pending purchase file has {} invalid operations; a copy was kept", invalid);
            this.setAside(false);
        }
        return entries;
    }

    @Override
    public void save(List<Entry> entries) {
        List<StoredEntry> operations = entries.stream()
                .map(e -> new StoredEntry(e.buyer().toString(), e.requestId(), e.productId(), e.rechecked(),
                        e.createdAtMillis()))
                .toList();
        String json = GSON.toJson(new StoredFile(VERSION, operations));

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
            LOGGER.error("Failed to save pending purchases: {}", this.file.getFileName(), e);
        }
    }

    /** 元のファイルを別名にする。move=falseなら、元のファイルを残したままcopyする。 */
    private void setAside(boolean move) {
        Path target = this.file.resolveSibling(this.file.getFileName() + ".corrupt-" + System.currentTimeMillis());
        try {
            if (move) {
                Files.move(this.file, target);
            } else {
                Files.copy(this.file, target);
            }
        } catch (IOException e) {
            LOGGER.error("Failed to set aside the pending purchase file: {}", this.file.getFileName(), e);
        }
    }

    private static Entry toEntry(StoredEntry raw) {
        if (raw == null || raw.buyer() == null || raw.requestId() == null || raw.requestId().isBlank()
                || raw.requestId().length() > MAX_REQUEST_ID_LENGTH
                || !ProductDetailRequestProcessor.isValidProductId(raw.productId())) {
            return null;
        }
        try {
            return new Entry(UUID.fromString(raw.buyer()), raw.requestId(), raw.productId(), raw.rechecked(),
                    raw.createdAtMillis());
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
