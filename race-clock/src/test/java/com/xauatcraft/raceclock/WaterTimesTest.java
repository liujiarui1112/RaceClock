package com.xauatcraft.raceclock;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Path;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

class WaterTimesTest {
    @Test void preservesOriginalModesAndOnlyPersistsFasterWaterResults(@TempDir Path directory) throws Exception {
        UUID player = UUID.randomUUID();
        var records = new BestTimes(directory);
        for (var mode : new RaceMode[]{RaceMode.BOAT,RaceMode.PARKOUR,RaceMode.ELYTRA})
            records.record(mode,player,"First",61000);
        records.flush();
        records = new BestTimes(directory);
        records.record(RaceMode.WATER,player,"First",35000);
        records.record(RaceMode.WATER,player,"Second",45000);
        assertEquals(35000,records.best(RaceMode.WATER,player).bestTimeMs());
        records.record(RaceMode.WATER,player,"NewName",25000);
        records.flush();
        records = new BestTimes(directory);
        for (var mode:RaceMode.values())
            assertEquals(mode==RaceMode.WATER?25000:61000,records.best(mode,player).bestTimeMs());
        assertEquals("NewName",records.best(RaceMode.WATER,player).playerName());
    }

    @Test void deleteOnlyExactRecords(@TempDir Path dir) throws Exception {
        var records = new BestTimes(dir);
        var a=UUID.randomUUID();
        var b=UUID.randomUUID();
        records.record(RaceMode.WATER,a,"Test",400);
        records.record(RaceMode.BOAT,a,"OldName",300);
        records.record(RaceMode.WATER,b,"Tester",250);
        assertTrue(records.matching("Tes",null).isEmpty());
        var before=records.matching("test",RaceMode.WATER);
        records.record(RaceMode.WATER,a,"Test",350);
        assertThrows(IllegalArgumentException.class,()->records.delete(before));
        records.delete(records.matching("tEst",RaceMode.WATER));
        assertEquals(1,records.matching(a.toString(),null).size());
        records.record(RaceMode.PARKOUR,b,"OldName",100);
        assertThrows(IllegalArgumentException.class,()->records.matching("OldName",null));
        records.delete(records.matching(a.toString(),null));
        var after=new BestTimes(dir);
        assertTrue(after.matching(a.toString(),null).isEmpty());
        assertEquals(2,after.matching(b.toString(),null).size());
    }
    @Test void deleteEachEventIndependently(@TempDir Path dir) throws Exception {
        for (RaceMode selected : RaceMode.values()) {
            Path folder = java.nio.file.Files.createDirectories(dir.resolve(selected.id));
            UUID a = UUID.randomUUID(), b = UUID.randomUUID();
            BestTimes times = new BestTimes(folder);
            for (RaceMode mode : RaceMode.values()) {
                times.record(mode, a, "Alice", 4200);
                times.record(mode, b, "Bob", 3200);
            }
            times.flush();
            times.delete(times.matching("Alice", RaceMode.parse(selected.label)));
            BestTimes reload = new BestTimes(folder);
            for (RaceMode mode : RaceMode.values()) {
                assertEquals(mode == selected, reload.best(mode,a) == null);
                assertEquals(3200, reload.best(mode,b).bestTimeMs());
            }
        }
    }
}
