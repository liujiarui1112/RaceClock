package com.xauatcraft.raceclock;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

final class BestTimes {
    private static final int VERSION = 1;
    private static final Gson JSON = new GsonBuilder().setPrettyPrinting().create();

    record Entry(String gameId, UUID playerUuid, String playerName, long bestTimeMs, String achievedAt) {}
    private record Key(String gameId, UUID uuid) {}
    private record FileData(int schemaVersion, List<Entry> bestTimes) {}

    private final Path file;
    private final Map<Key, Entry> entries = new HashMap<>();
    private boolean dirty;

    BestTimes(Path directory) throws IOException {
        Files.createDirectories(directory);
        file = directory.resolve("best-times.json");
        if (!Files.exists(file)) {
            dirty = true;
            flush();
            return;
        }
        try (var reader = Files.newBufferedReader(file)) {
            FileData data = JSON.fromJson(reader, FileData.class);
            if (data == null || data.schemaVersion != VERSION || data.bestTimes == null) {
                throw new IOException("Unsupported best-times.json format");
            }
            for (Entry entry : data.bestTimes) {
                RaceMode mode = RaceMode.parse(entry.gameId);
                var key = new Key(mode.id, entry.playerUuid);
                if (!mode.id.equals(entry.gameId) || entry.playerUuid == null || entry.playerName == null || entry.bestTimeMs < 0
                        || entries.putIfAbsent(key, entry) != null) {
                    throw new IOException("Invalid or duplicate best-times.json record");
                }
                Instant.parse(entry.achievedAt);
            }
        } catch (JsonParseException | IllegalArgumentException | NullPointerException | java.time.DateTimeException error) {
            throw new IOException("Invalid best-times.json. The original file was retained.", error);
        }
    }

    Entry record(RaceMode mode, UUID id, String name, long millis) {
        var key = new Key(mode.id, id);
        Entry before = entries.get(key);
        if (before != null && before.bestTimeMs <= millis) {
            return before;
        }
        Entry best = new Entry(mode.id, id, name, millis, Instant.now().toString());
        entries.put(key, best);
        dirty = true;
        return best;
    }

    Entry best(RaceMode mode, UUID id) {
        return entries.get(new Key(mode.id, id));
    }

    void flush() throws IOException {
        if (!dirty) {
            return;
        }
        List<Entry> sorted = entries.values().stream().sorted(Comparator.comparing(Entry::gameId)
                .thenComparingLong(Entry::bestTimeMs).thenComparing(Entry::playerUuid)).toList();
        AtomicFiles.write(file, JSON.toJson(new FileData(VERSION, sorted)) + "\n");
        dirty = false;
    }
}
