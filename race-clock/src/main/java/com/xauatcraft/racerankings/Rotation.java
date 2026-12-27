package com.xauatcraft.racerankings;

import com.xauatcraft.raceclock.RaceMode;
import com.xauatcraft.racerankings.BestTimes.Time;

import java.util.List;
import java.util.Map;

final class Rotation {
    static final int PAGE_SIZE = 10;
    static final long PAGE_TICKS = 200;
    private static final RaceMode[] EVENTS = RaceMode.values();

    record Personal(int rank, Time time) {}
    record Page(RaceMode race, int offset, List<Time> rows, Map<java.util.UUID,Personal> personal) {}

    private Map<java.util.UUID,Personal> personal = Map.of();
    private void load(List<Time> entries) {
        times = entries;
        var indexById = new java.util.HashMap<java.util.UUID,Personal>();
        for (int n=0; n<times.size(); n++) {
            Time entry = times.get(n);
            indexById.put(entry.uuid(), new Personal(n+1, entry));
        }
        personal = Map.copyOf(indexById);
    }

    private int index = -1;
    private int offset;
    private List<Time> times = List.of();

    Page refresh(Map<RaceMode, List<Time>> available) {
        if (index < 0) return advance(available);
        load(available.getOrDefault(EVENTS[index], List.of()));
        if (offset >= times.size()) offset = Math.max(0, (times.size() - 1) / PAGE_SIZE * PAGE_SIZE);
        return page();
    }

    Page advance(Map<RaceMode, List<Time>> available) {
        if (index < 0 || times.size() - offset <= PAGE_SIZE) {
            index = (index + 1) % EVENTS.length;
            offset = 0;
            load(available.getOrDefault(EVENTS[index], List.of()));
        } else {
            offset += PAGE_SIZE;
        }
        return page();
    }

    private Page page() {
        int end = offset + Math.min(PAGE_SIZE, times.size() - offset);
        return new Page(EVENTS[index], offset, times.subList(offset, end), personal);
    }
}
