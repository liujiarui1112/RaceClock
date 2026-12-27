package com.xauatcraft.raceclock;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class RaceRulesTest {
    @TempDir Path data;

    @Test void portalIsAvailableOnlyForTheTwoQueueModes() {
        assertTrue(RaceMode.ELYTRA.supportsPortal());
        assertTrue(RaceMode.BOAT.supportsPortal());
        assertFalse(RaceMode.PARKOUR.supportsPortal());
        assertFalse(RaceMode.WATER.supportsPortal());
    }

    @Test void entranceNamesDoNotChangeScoreboardTitles() {
        assertEquals("加入飞行大赛", RaceMode.ELYTRA.entranceLabel());
        assertEquals("加入冰船狂飙", RaceMode.BOAT.entranceLabel());
        assertEquals("加入跑酷王国", RaceMode.PARKOUR.entranceLabel());
        assertEquals("加入心跳水立方", RaceMode.WATER.entranceLabel());
        assertEquals("心跳水立方", RaceMode.WATER.label);
    }

    @Test void onlyCompletedWatercubeUsesOneLobbyLink() {
        for (RaceMode mode : RaceMode.values()) {
            var session = new Races.Session(mode, Races.Phase.LIVE, null, false);
            for (boolean finished : new boolean[]{false, true}) {
                var expected = finished && mode == RaceMode.WATER
                        ? com.xauatcraft.minigame.GameChat.link("返回大厅", "/raceclock lobby " + session.token)
                        : com.xauatcraft.minigame.GameChat.controls("/raceclock", finished, mode.id, session.token);
                assertEquals(expected, Races.controls(session, finished));
            }
        }
    }

    @Test void manualExitAlwaysOffersBothDestinations() {
        for (RaceMode mode : RaceMode.values()) {
            var run = new Races.Session(mode, Races.Phase.LIVE, null, false);
            assertEquals(com.xauatcraft.minigame.GameChat.controls("/raceclock", true, mode.id, run.token),
                    Races.exitControls(run));
        }
    }

    @Test void arrowMatchesMinecraftLookAndAnimation(){
        for(float yaw:new float[]{0,90,180,-90,27.35f,-131.7f,179.9f})
            for(float pitch:new float[]{0,-90,90,-31.8f,52.4f}){
                var heading=new FlightGuide.Heading(yaw,pitch);
                var cfg=new org.bukkit.configuration.MemoryConfiguration();
                heading.write(cfg);
                assertEquals(heading,FlightGuide.Heading.read(cfg));
                var m=heading.orient(new org.joml.Matrix4f().translation(3,7,5));
                var delta=m.transformPosition(new org.joml.Vector3f(-4.5f,0,0))
                    .sub(m.transformPosition(new org.joml.Vector3f(2,0,0))).normalize();
                var look=new org.bukkit.Location(null,0,0,0,yaw,pitch).getDirection();
                assertEquals(look.getX(),delta.x,1e-5);
                assertEquals(look.getY(),delta.y,1e-5);
                assertEquals(look.getZ(),delta.z,1e-5);
            }
    }

    @Test void legacyArrowDirections(){
        var cfg=new org.bukkit.configuration.MemoryConfiguration();
        for(int i=0;i<4;i++){
            cfg.set("face",i);
            assertEquals(new FlightGuide.Heading(90*i,0),FlightGuide.Heading.read(cfg));
        }
    }

    @Test void flightRingGeometry(){
        var ring=new Course.Ring(1,100,5,0);
        assertEquals(.5,ring.cross(1,100,-195,1,100,205),1e-8);
        assertEquals(.5,ring.cross(1,108.99,15,1,108.99,-5),1e-8);
        assertFalse(Double.isFinite(ring.cross(1,109,0,1,109,10)));
        assertFalse(Double.isFinite(ring.cross(8,107,0,8,107,10)));
        assertFalse(Double.isFinite(ring.cross(0,100,5,2,100,5)));
        assertFalse(Double.isFinite(ring.cross(0,100,2,0,100,4)));
        assertEquals(.5,new Course.Ring(0,0,0,45).cross(-5,0,5,5,0,-5),1e-8);
    }

    @Test void legacyFlightAndNewRingPersistSeparately(){
        var cfg=new org.bukkit.configuration.MemoryConfiguration();
        String path=RaceMode.ELYTRA.path()+".checkpoints.1";
        var box=Course.Gate.bounds(new Course.Point("w",2,20,10),new Course.Point("w",2,30,20));
        box.write(cfg,path);
        var ring=Course.readChecks(cfg,RaceMode.ELYTRA).getFirst();
        assertEquals(new Course.Ring(2.5,25.5,15.5,90),ring.ring());
        ring.write(cfg,path);
        assertEquals(ring,Course.readChecks(cfg,RaceMode.ELYTRA).getFirst());
        box.write(cfg,RaceMode.BOAT.path()+".checkpoints.1");
        assertEquals(box,Course.readChecks(cfg,RaceMode.BOAT).getFirst());
    }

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
