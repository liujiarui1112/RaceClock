package com.xauatcraft.racerankings;

import com.xauatcraft.raceclock.RaceMode;
import com.xauatcraft.raceclock.BestTimes.Entry;
import static com.xauatcraft.raceclock.BestTimes.readRecords;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Logger;

final class BestTimes {
    record Time(UUID uuid, String name, long millis, Instant achievedAt) {}
    private record Stamp(Object key, java.nio.file.attribute.FileTime modified, long size) {}
    private static final Comparator<Time> ORDER = Comparator.comparingLong(Time::millis).thenComparing(Time::achievedAt)
            .thenComparing(Time::uuid);

    private final Path file;
    private final Logger logger;
    private volatile Map<RaceMode, List<Time>> snapshot = Map.of();
    private volatile boolean ready;
    private Stamp stamp;
    private String lastError;

    BestTimes(Path file, Logger logger) {
        this.file = file;
        this.logger = logger;
    }

    Map<RaceMode, List<Time>> snapshot() {
        return snapshot;
    }

    boolean ready() {
        return ready;
    }

    synchronized void refresh() {
        try {
            BasicFileAttributes attributes = Files.readAttributes(file, BasicFileAttributes.class);
            var current = new Stamp(attributes.fileKey(), attributes.lastModifiedTime(), attributes.size());
            if (!current.equals(stamp)) {
                snapshot = read(file);
                stamp = current;
            }
            lastError = null;
        } catch (NoSuchFileException missing) {
            stamp = null;
            lastError = null;
        } catch (IOException error) {
            String description = error.getMessage();
            if (!java.util.Objects.equals(lastError, description)) {
                logger.warning("Could not read " + file + ": " + description);
                lastError = description;
            }
        } finally {
            ready = true;
        }
    }

    static Map<RaceMode, List<Time>> read(Path file) throws IOException {
        try {
            Map<RaceMode, Map<UUID, Time>> unique = new EnumMap<>(RaceMode.class);
            for (Entry entry : readRecords(file)) {
                if (entry == null || entry.gameId() == null) {
                    throw new IOException("Missing race ID in a record");
                }
                RaceMode race = RaceMode.byId(entry.gameId());
                if (race == null) {
                    continue;
                }
                if (entry.playerUuid() == null || entry.playerName() == null || entry.playerName().isBlank() || entry.bestTimeMs() < 0
                        || entry.achievedAt() == null) {
                    throw new IOException("Invalid " + race.id + " record");
                }
                var time = new Time(entry.playerUuid(), entry.playerName(), entry.bestTimeMs(), Instant.parse(entry.achievedAt()));
                unique.computeIfAbsent(race, ignored -> new HashMap<>()).merge(entry.playerUuid(), time,
                        (left, right) -> ORDER.compare(left, right) <= 0 ? left : right);
            }
            Map<RaceMode, List<Time>> sorted = new EnumMap<>(RaceMode.class);
            unique.forEach((race, players) -> {
                var results = new ArrayList<>(players.values());
                results.sort(ORDER);
                sorted.put(race, List.copyOf(results));
            });
            return Map.copyOf(sorted);
        } catch (DateTimeParseException error) {
            throw new IOException("Invalid best-times.json", error);
        }
    }
}
