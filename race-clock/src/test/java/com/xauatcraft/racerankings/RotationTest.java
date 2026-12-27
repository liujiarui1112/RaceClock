package com.xauatcraft.racerankings;

import com.xauatcraft.raceclock.RaceMode;
import com.xauatcraft.racerankings.BestTimes.Time;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Logger;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.*;

class RotationTest {
    @TempDir Path directory;

    @Test
    void playsAllPagesOfEachRaceBeforeRepeating() {
        Map<RaceMode, List<Time>> data = Map.of(RaceMode.ELYTRA, results(23), RaceMode.BOAT, results(11), RaceMode.PARKOUR, results(2));
        var rotation = new Rotation();
        assertPage(rotation.advance(data), RaceMode.ELYTRA, 0, 10);
        assertPage(rotation.advance(data), RaceMode.ELYTRA, 10, 10);
        assertPage(rotation.advance(data), RaceMode.ELYTRA, 20, 3);
        assertPage(rotation.advance(data), RaceMode.BOAT, 0, 10);
        assertPage(rotation.advance(data), RaceMode.BOAT, 10, 1);
        assertPage(rotation.advance(data), RaceMode.PARKOUR, 0, 2);
        assertPage(rotation.advance(data), RaceMode.WATER, 0, 0);
        assertPage(rotation.advance(data), RaceMode.ELYTRA, 0, 10);
        assertEquals(200, Rotation.PAGE_TICKS);
    }

    @Test
    void finishesExistingRacePagesBeforeUsingNewSnapshot() {
        var rotation = new Rotation();
        assertPage(rotation.advance(Map.of(RaceMode.ELYTRA, results(11))), RaceMode.ELYTRA, 0, 10);
        assertPage(rotation.advance(Map.of(RaceMode.ELYTRA, results(2))), RaceMode.ELYTRA, 10, 1);
        assertPage(rotation.advance(Map.of()), RaceMode.BOAT, 0, 0);
        assertPage(rotation.advance(Map.of()), RaceMode.PARKOUR, 0, 0);
        assertPage(rotation.advance(Map.of()), RaceMode.WATER, 0, 0);
        assertPage(rotation.advance(Map.of(RaceMode.ELYTRA, results(2))), RaceMode.ELYTRA, 0, 2);
    }

    @Test
    void keepsFastestRecordAndOrdersTiesByCompletionTime() throws Exception {
        Path file = directory.resolve("best-times.json");
        Files.writeString(file, """
                {"schemaVersion":1,"bestTimes":[
                {"gameId":"elytra","playerUuid":"00000000-0000-0000-0000-000000000001","playerName":"Old","bestTimeMs":5000,"achievedAt":"2026-12-14T09:00:00Z"},
                {"gameId":"elytra","playerUuid":"00000000-0000-0000-0000-000000000001","playerName":"Alex","bestTimeMs":3000,"achievedAt":"2026-12-14T09:10:00Z"},
                {"gameId":"elytra","playerUuid":"00000000-0000-0000-0000-000000000002","playerName":"Steve","bestTimeMs":3000,"achievedAt":"2026-12-14T09:00:00Z"},
                {"gameId":"iceboat","playerUuid":"00000000-0000-0000-0000-000000000001","playerName":"Alex","bestTimeMs":2900,"achievedAt":"2026-12-14T09:20:00Z"}]}
                """);
        var source = new BestTimes(file, Logger.getAnonymousLogger());
        source.refresh();
        assertTrue(source.ready());
        assertEquals(List.of("Steve", "Alex"), source.snapshot().get(RaceMode.ELYTRA).stream().map(Time::name).toList());
        assertEquals(2900, source.snapshot().get(RaceMode.BOAT).getFirst().millis());
        assertEquals("01:23:045", com.xauatcraft.raceclock.RaceRules.time(83_045));
        assertEquals("100:00:000", com.xauatcraft.raceclock.RaceRules.time(6_000_000));
        var saved = source.snapshot();
        Files.writeString(file, "incomplete");
        source.refresh();
        assertSame(saved, source.snapshot());
    }

    @Test void refreshDropsDeletedLastPage() {
        Rotation r=new Rotation();
        var prior=Map.of(RaceMode.ELYTRA,results(11));
        r.advance(prior);r.advance(prior);
        assertPage(r.refresh(Map.of(RaceMode.ELYTRA,results(10))),RaceMode.ELYTRA,0,10);
        assertPage(r.refresh(Map.of()),RaceMode.ELYTRA,0,0);
    }

    @Test void personalRankAcrossAllPagesAndGames() {
        var data = new java.util.EnumMap<RaceMode,List<Time>>(RaceMode.class);
        for (var race: RaceMode.values()) data.put(race, results(21));
        Rotation rotation = new Rotation();
        for (var race: RaceMode.values()) {
            for (int offset : new int[]{0,10,20}) {
                var page = rotation.advance(data);
                assertPage(page,race,offset,offset == 20 ? 1 : 10);
                var self = page.personal().get(new UUID(0,10));
                assertEquals(11,self.rank());
                if (offset == 10) assertEquals(self.time(),page.rows().getFirst());
                assertEquals(null,page.personal().get(new UUID(1,10)));
            }
        }
    }

    private static List<Time> results(int size) {
        return IntStream.range(0, size).mapToObj(index -> new Time(new UUID(0, index), "Player" + index, index, Instant.EPOCH)).toList();
    }

    private static void assertPage(Rotation.Page page, RaceMode race, int offset, int size) {
        assertEquals(race, page.race());
        assertEquals(offset, page.offset());
        assertEquals(size, page.rows().size());
        if (size > 0) {
            assertEquals(offset, page.rows().getFirst().millis());
        }
    }
}
