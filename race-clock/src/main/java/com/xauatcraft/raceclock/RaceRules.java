package com.xauatcraft.raceclock;

import java.util.Locale;

public final class RaceRules {
    static final int TICKS = 20;
    static final int FREEZE_TICKS = 10 * TICKS;

    private RaceRules() {}

    static long queueDeadline(long now, long deadline, int players) {
        if (players < 2) {
            return -1;
        }
        int seconds = players >= 8 ? 10 : players >= 6 ? 15 : players >= 4 ? 20 : 30;
        long proposed = now + seconds * TICKS;
        return deadline < 0 ? proposed : Math.min(deadline, proposed);
    }

    static long seconds(long ticks) {
        return (Math.max(0, ticks) + TICKS - 1) / TICKS;
    }

    public static String time(long millis) {
        return String.format(Locale.ROOT, "%02d:%02d:%03d", millis / 60_000, millis / 1_000 % 60, millis % 1_000);
    }

    static final class Clock {
        private long startingAt;
        private long accumulated;
        private boolean running;

        void resume(long now) {
            startingAt = now;
            running = true;
        }

        void pause(long now) {
            if (running) {
                accumulated += Math.max(0, now - startingAt);
                running = false;
            }
        }

        long millis(long now) {
            return (accumulated + (running ? Math.max(0, now - startingAt) : 0)) / 1_000_000;
        }
    }
}
