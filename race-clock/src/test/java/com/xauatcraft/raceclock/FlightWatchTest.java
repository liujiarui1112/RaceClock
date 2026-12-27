package com.xauatcraft.raceclock;

import org.junit.jupiter.api.Test;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;
import static org.junit.jupiter.api.Assertions.*;

class FlightWatchTest {
    @Test void onlyFlightShowsTheFuelReminderUntilFiveSeconds() {
        for (int seconds = 10; seconds > 0; seconds--) {
            var title = Races.countdownTitle(RaceMode.ELYTRA, seconds);
            var expected = seconds > 5
                    ? net.kyori.adventure.text.Component.text("请注意你的燃料！",
                            net.kyori.adventure.text.format.NamedTextColor.RED)
                    : net.kyori.adventure.text.Component.empty();
            assertEquals(expected, title.subtitle());
            for (RaceMode mode : RaceMode.values()) {
                if (mode != RaceMode.ELYTRA)
                    assertEquals(net.kyori.adventure.text.Component.empty(), Races.countdownTitle(mode, seconds).subtitle());
            }
        }
    }

    @Test void requiresBothNoRocketsAndAtLeastThreeRemainingRings() {
        for (int left = 0; left <= 12; left++) {
            assertFalse(FlightWatch.shouldRetire(left, true));
            assertEquals(left >= 3, FlightWatch.shouldRetire(left, false));
        }
    }

    @Test void fourNamesPerPageSortedWithoutCaseOrGhostSlots() {
        var pilots = Stream.of("zed", "Beta", "alpha", "Zane", "delta", "CY", "echo", "Max", "fox")
                .map(name -> new FlightWatch.Pilot(UUID.randomUUID(), name, UUID.randomUUID()))
                .sorted(FlightWatch.BY_NAME).toList();
        assertEquals(List.of("alpha","Beta","CY","delta"), names(FlightWatch.slice(pilots, 0)));
        assertEquals(List.of("echo","fox","Max","Zane"), names(FlightWatch.slice(pilots, 1)));
        assertEquals(List.of("zed"), names(FlightWatch.slice(pilots, 2)));
        assertEquals(FlightWatch.slice(pilots, 1), FlightWatch.slice(pilots.subList(0, 8), 2));
        assertTrue(FlightWatch.slice(List.of(), 0).isEmpty());
        assertEquals(0, FlightWatch.lastPage(4));
        assertEquals(1, FlightWatch.lastPage(5));
    }

    private List<String> names(List<FlightWatch.Pilot> pilots) {
        return pilots.stream().map(FlightWatch.Pilot::name).toList();
    }

    @Test void nineEqualStepsWithClampedEndpoints() {
        assertEquals(.1f, FlightWatch.flySpeed(1));
        assertEquals(FlightWatch.flySpeed(1), FlightWatch.flySpeed(0));
        assertEquals(FlightWatch.flySpeed(9), FlightWatch.flySpeed(10));
        assertEquals(66.906, FlightWatch.flySpeed(9) * .98 * 20 / (.09 * 2), .001);
        double step = (FlightWatch.flySpeed(9) - FlightWatch.flySpeed(1)) / 8;
        for (int i = 1; i < 9; i++)
            assertEquals(step, FlightWatch.flySpeed(i + 1) - FlightWatch.flySpeed(i), 1e-6);
    }

    @Test void retiredSessionCannotBeCountedAsRacing() {
        var s = new Races.Session(RaceMode.ELYTRA, Races.Phase.WATCHING, null, false);
        assertFalse(s.racing());
        assertFalse(s.locked());
    }

    private static Races.Session flight(UUID launch, Races.Phase phase) {
        var run = new Races.Session(RaceMode.ELYTRA, phase, null, false);
        run.flightRound = launch;
        return run;
    }

    @Test void crossingTheLineEndsTheRoundEvenBeforeTheResultsScreen() {
        UUID launch = UUID.randomUUID();
        var watcher = flight(launch, Races.Phase.WATCHING);
        var pilot = flight(launch, Races.Phase.FROZEN);
        var finished = flight(launch, Races.Phase.RESULT);
        var group = List.of(watcher, pilot, finished);
        for (var state : List.of(Races.Phase.FROZEN, Races.Phase.LIVE, Races.Phase.REWIND)) {
            pilot.phase = state;
            assertTrue(Races.activeFlights(group).contains(launch));
        }
        pilot.phase = Races.Phase.FINISHING;
        assertTrue(pilot.racing()); // A locked result must not count as a pilot still flying.
        assertTrue(Races.activeFlights(group).isEmpty());
        assertEquals(30, RaceMode.ELYTRA.returnSeconds);
    }

    @Test void soloRetirementAllRetiredAndLastPilotLeavingReleaseOnlyTheirOwnObservers() {
        UUID first = UUID.randomUUID(), second = UUID.randomUUID();
        var watcher = flight(first, Races.Phase.WATCHING);
        var peer = flight(first, Races.Phase.LIVE);
        var other = flight(second, Races.Phase.LIVE);
        var queued = flight(null, Races.Phase.QUEUED);
        var boat = new Races.Session(RaceMode.BOAT, Races.Phase.LIVE, null, false);
        assertTrue(Races.activeFlights(List.of(watcher)).isEmpty());
        assertEquals(java.util.Set.of(first, second), Races.activeFlights(List.of(watcher, peer, other)));
        assertEquals(java.util.Set.of(second), Races.activeFlights(List.of(watcher, other, queued, boat)));
        peer.phase = Races.Phase.WATCHING;
        assertEquals(java.util.Set.of(second), Races.activeFlights(List.of(peer, watcher, other, queued, boat)));
    }

    @Test void retirementOffersOnlyTwoDirectDestinations() {
        var watcher = flight(UUID.randomUUID(), Races.Phase.WATCHING);
        var message = Races.observerMessage(watcher);
        var links = new java.util.ArrayList<net.kyori.adventure.text.Component>();
        message.iterable(net.kyori.adventure.text.ComponentIteratorType.DEPTH_FIRST)
                .forEach(part -> { if (part.clickEvent() != null) links.add(part); });
        assertEquals(List.of(
                com.xauatcraft.minigame.GameChat.link("返回入口", "/raceclock return elytra"),
                com.xauatcraft.minigame.GameChat.link("返回大厅", "/raceclock lobby " + watcher.token)), links);
    }
}
