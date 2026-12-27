package com.xauatcraft.raceclock;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class RaceRulesTest {
    @TempDir Path data;

    @Test
    void deadlineOnlyShortensUntilQueueDropsBelowTwo() {
        assertEquals(-1, RaceRules.queueDeadline(0, -1, 1));
        long due = RaceRules.queueDeadline(20, -1, 2);
        assertEquals(620, due);
        assertEquals(due, RaceRules.queueDeadline(60, due, 3));
        due = RaceRules.queueDeadline(60, due, 4);
        assertEquals(460, due);
        assertEquals(due, RaceRules.queueDeadline(65, due, 2));
        assertEquals(370, RaceRules.queueDeadline(70, due, 6));
        assertEquals(270, RaceRules.queueDeadline(70, due, 8));
        assertEquals(-1, RaceRules.queueDeadline(75, due, 1));
        assertEquals(677, RaceRules.queueDeadline(77, -1, 2));
        assertEquals(95, RaceRules.queueDeadline(90, 95, 8));
    }

    @Test
    void pauseDoesNotCountUntilRestart() {
        var clock = new RaceRules.Clock();
        assertEquals(0, clock.millis(90_000_000));
        clock.resume(100_000_000);
        clock.pause(357_700_000);
        assertEquals(257, clock.millis(950_000_000));
        clock.resume(1_000_000_000);
        clock.pause(1_003_500_000);
        assertEquals(261, clock.millis(3_000_000_000L));
        assertEquals("01:23:045", RaceRules.time(83_045));
        assertEquals("123:59:001", RaceRules.time(123L * 60_000 + 59_001));
    }

    @Test
    void fastSegmentFindsThinGateAndOnlyItsRealEdges() {
        var a = gate(4);
        var b = gate(8);
        double f = a.enter(.5, 82.4, .3, 12, 82.4, .3);
        assertEquals((4 - .5) / (12 - .5), f, 1e-8);
        assertTrue(f < b.enter(.5, 82.4, .3, 12, 82.4, .3));
        assertTrue(Double.isInfinite(a.enter(.5, 83, .3, 12, 83, .3)));
        assertEquals(1, a.enter(0, 82.1, .3, 4, 82.1, .3));
        assertEquals(0, a.enter(4.5, 82.1, .3, 4.5, 82.1, .3));
        assertEquals(1.0 / 3, a.enter(6, 82.1, .3, 3, 82.1, .3), 1e-8);
    }

    @Test
    void bestTimesPersistOnlyFastestPerModeAndUuid() throws Exception {
        UUID player = UUID.randomUUID();
        BestTimes bests = new BestTimes(data);
        assertEquals(5600, bests.record(RaceMode.BOAT, player, "Before", 5600).bestTimeMs());
        assertEquals(5600, bests.record(RaceMode.BOAT, player, "Renamed", 6100).bestTimeMs());
        assertEquals(4800, bests.record(RaceMode.BOAT, player, "Renamed", 4800).bestTimeMs());
        bests.record(RaceMode.PARKOUR, player, "Renamed", 6200);
        bests.flush();
        BestTimes restored = new BestTimes(data);
        assertEquals(4800, restored.best(RaceMode.BOAT, player).bestTimeMs());
        assertEquals("Renamed", restored.best(RaceMode.BOAT, player).playerName());
        assertEquals(6200, restored.best(RaceMode.PARKOUR, player).bestTimeMs());
        assertNull(restored.best(RaceMode.ELYTRA, player));
        try (var files = Files.list(data)) {
            assertEquals(1, files.count());
        }
    }

    private static Course.Gate gate(int x) {
        var point = new Course.Point("test", x, 82, 0);
        return Course.Gate.bounds(point, point);
    }
}
