package com.xauatcraft.raceclock;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FlightLinksTest {
    private static final String BASE = "courses.elytra.checkpoints.";
    private static final List<Course.Gate> RINGS = List.of(ring(3), ring(8), ring(16));
    private static Course.Gate ring(double x) {
        return Course.Gate.circular("world", new Course.Ring(x, 70, -1.5, 32));
    }

    private static List<Course.Gate> apply(List<Course.Gate> points, String text) {
        return FlightLinks.parse(text.split(" ")).apply(points,
                id -> switch (id) { case 1,2,3,6,31 -> "world"; case 9 -> "other"; default -> null; });
    }

    @Test void finishHasFiveBlockWidthAndOnlyThreeBlockOpening() {
        var frame = new Course.FinishFrame("world", 0, 80, 0, 0);
        assertEquals(5, 2 * Course.FinishFrame.HALF);
        assertEquals(3, 2 * Course.FinishFrame.OPEN);
        assertEquals(.5, frame.cross(1.49,81.49,-100,1.49,81.49,100), 1e-7);
        assertEquals(.5, frame.cross(0,80,1,0,80,-1), 1e-7);
        assertFalse(Double.isFinite(frame.cross(1.5,80,-3,1.5,80,3)));
        assertFalse(Double.isFinite(frame.cross(0,78.5,-3,0,78.5,3)));
        assertFalse(Double.isFinite(frame.cross(0,82,-3,0,82,3)));
        assertFalse(Double.isFinite(frame.cross(-1,80,0,1,80,0)));
        assertFalse(Double.isFinite(frame.cross(0,80,-10,0,80,-1)));
    }

    @Test void rotatedFinishMatchesItsDisplayAndSurvivesReload() throws Exception {
        var frame = new Course.FinishFrame("world", -8.25, 42.5, 2.5, 37.5f);
        double s = Math.sin(Math.toRadians(frame.yaw())), c = Math.cos(Math.toRadians(frame.yaw()));
        for (double offset : new double[]{-2, -1.5, -1.49, 0, 1.49, 1.5, 2}) {
            double x = frame.x()+offset*c, z=frame.z()+offset*s;
            double t=frame.gate().enter(x+s*12,43,z-c*12,x-s*12,43,z+c*12);
            assertEquals(Math.abs(offset)<1.5,Double.isFinite(t));
        }
        var cfg = new YamlConfiguration();
        String path = "courses.elytra.finish";
        assertNull(Course.FinishFrame.read(cfg));
        frame.gate().write(cfg, path);
        var fresh = new YamlConfiguration();
        fresh.loadFromString(cfg.saveToString());
        assertEquals(frame, Course.FinishFrame.read(fresh));
        var box = Course.Gate.bounds(new Course.Point("world",0,80,0),new Course.Point("world",2,88,5));
        box.write(fresh,path);
        assertNull(Course.FinishFrame.read(fresh));
        assertEquals(box,Course.Gate.read(fresh,path,false));
    }

    @Test void multiConnectIsAdditiveIdempotentAndShared() {
        var points = apply(RINGS, "31 2 2 connect 1");
        assertEquals(List.of(2, 31), points.getFirst().arrows());
        assertEquals(points, apply(points, "2 31 CONNECT 1"));
        points = apply(points, "1 connect 1");
        points = apply(points, "31 6 connect 2");
        assertEquals(List.of(1,2,31), points.getFirst().arrows());
        assertEquals(List.of(6,31), points.get(1).arrows());
        assertTrue(points.getLast().arrows().isEmpty());
        points = apply(points, "1 6 disconnect");
        assertEquals(List.of(2,31), points.getFirst().arrows());
        assertEquals(List.of(31), points.get(1).arrows());
    }

    @Test void rejectAmbiguousInvalidAndCrossWorldCommandsWithoutPartialChanges() {
        var points = apply(RINGS, "1 2 connect 1");
        for (var bad : List.of("", "connect 2", "2", "1 2", "1 connect", "1 connect 2 3",
                "1 connect 2 connect 1", "1 2 connect 0", "1 connect 4", "1 connect -2",
                "0 connect 1", "A connect 1", "1 999999999999 connect 2",
                "2 4 connect 3", "2 9 connect 2", "1 disconnect 2 3","1 disconnect 0","2 999 disconnect 1")) {
            assertThrows(IllegalArgumentException.class, () -> apply(points, bad), bad);
            assertEquals(List.of(1, 2), points.getFirst().arrows());
            assertTrue(points.get(1).arrows().isEmpty());
        }
    }

    @Test void checkpointOrderAndRemovalSurviveYamlRestart() throws Exception {
        var cfg = new YamlConfiguration();
        var points = new ArrayList<>(apply(apply(RINGS, "1 3 connect 2"), "6 connect 1"));
        Collections.swap(points, 2, 1);
        points.removeFirst();
        points.set(1, ring(42).withArrows(points.get(1).arrows()));
        for (int i = 0; i < points.size(); i++) points.get(i).write(cfg, BASE + (i + 1));
        var reloaded = new YamlConfiguration();
        reloaded.loadFromString(cfg.saveToString());
        var saved = Course.readChecks(reloaded, RaceMode.ELYTRA);
        assertEquals(points, saved);
        assertTrue(saved.getFirst().arrows().isEmpty());
        assertEquals(List.of(1,3), saved.getLast().arrows());
        assertFalse(reloaded.contains(BASE + "1.arrows"));
    }

    @Test void tabCompletionDistinguishesArrowIdsFromOneDestination() {
        var arrows = List.of(2,4,6,32);
        assertEquals(List.of("list","arrow","checkpoint","ring","all","off","2","4","6","32"), FlightLinks.suggest(new String[]{""}, arrows, 2));
        assertEquals(List.of("connect","disconnect","6","32"), FlightLinks.suggest(new String[]{"2","4",""}, arrows, 2));
        assertEquals(List.of("1","2"), FlightLinks.suggest(new String[]{"2","4","connect",""}, arrows, 2));
        assertTrue(FlightLinks.suggest(new String[]{"2","connect","1",""}, Set.of(2), 2).isEmpty());
    }

    @Test void sharedArrowSurvivesRestartAndSelectiveRemoval() throws Exception {
        var four = List.of(ring(1), ring(2), ring(3), ring(4));
        var points = apply(apply(four, "1 2 connect 3"), "2 3 connect 4");
        assertEquals(points, apply(points, "2 3 3 connect 4"));
        var config = new YamlConfiguration();
        for (int i = 0; i < points.size(); i++) points.get(i).write(config, BASE + (i + 1));
        var reloaded = new YamlConfiguration();
        reloaded.loadFromString(config.saveToString());
        points = Course.readChecks(reloaded, RaceMode.ELYTRA);
        assertEquals(List.of(1,2), points.get(2).arrows());
        assertEquals(List.of(2,3), points.get(3).arrows());
        var removed = apply(points, "2 disconnect 3");
        assertEquals(List.of(1), removed.get(2).arrows());
        assertEquals(List.of(2,3), removed.get(3).arrows());
        var all = apply(points, "2 disconnect");
        assertEquals(List.of(1), all.get(2).arrows());
        assertEquals(List.of(3), all.get(3).arrows());
        assertEquals(List.of(), apply(points,"2 3 disconnect 4").get(3).arrows());
    }

    @Test void selectSeveralArrowsAndRingsInEitherOrderWithoutDuplicates() {
        var arrows = List.of(1,2,8);
        for (String command : List.of("arrow 1 2 1 checkpoint 3 4 4", "checkpoint 3 4 arrow 1 2",
                "arrow 1 checkpoint 3 arrow 2 checkpoint 4")) {
            var selection = FlightLinks.Selection.parse(command.split(" "), arrows, 4);
            assertEquals(List.of(1,2),selection.arrows());
            assertEquals(List.of(3,4),selection.checkpoints());
        }
        assertTrue(FlightLinks.Selection.parse(new String[]{"arrow","8"},arrows,0).checkpoints().isEmpty());
        assertTrue(FlightLinks.Selection.parse(new String[]{"checkpoint","3"},arrows,3).arrows().isEmpty());
        assertEquals(List.of("2","8","checkpoint","ring"), FlightLinks.suggest(new String[]{"arrow","1",""},arrows,4));
        assertEquals(List.of("1","2","4","arrow"), FlightLinks.suggest(new String[]{"arrow","1","checkpoint","3",""},arrows,4));
    }

    @Test void rejectIncompleteAndOutOfRangePreviewRequests() {
        for (String bad : List.of("arrow", "arrow 1 5","arrow 1 checkpoint","checkpoint 2 arrow 0",
                "arrow checkpoint 1", "checkpoint 1 5", "arrow 1 2 checkpoint 3 4 5",
                "checkpoint 99999999999", "arrow 2 1.1", "arrow 1 all"))
            assertThrows(IllegalArgumentException.class,
                    () -> FlightLinks.Selection.parse(bad.split(" "), List.of(1,2), 4), bad);
    }

    @Test void checkpointPreviewIncludesLinksButRingOnlyDoesNot() {
        var selection = FlightLinks.Selection.parse("ring 2 3 checkpoint 3 4 arrow 1 2".split(" "), List.of(1,2), 4);
        assertEquals(List.of(2,3,4), selection.checkpoints());
        assertEquals(Set.of(3,4), selection.withArrows());
        assertEquals(List.of(1,2), selection.arrows());
        assertEquals("绑定的指引箭头为 1、2。", FlightLinks.describe(ring(4).withArrows(List.of(1,2))));
        assertEquals("未绑定指引箭头。", FlightLinks.describe(ring(6)));
        assertTrue(FlightLinks.Selection.parse("ring 2 4".split(" "), List.of(), 4).withArrows().isEmpty());
    }
}
