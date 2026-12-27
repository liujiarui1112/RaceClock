package com.xauatcraft.raceclock;

import com.xauatcraft.minigame.Arrival;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class ArrivalTest {
    @Test void compassAndWrap() {
        assertEquals(Arrival.SOUTH, Arrival.nearest(-38));
        assertEquals(Arrival.WEST, Arrival.nearest(77));
        assertEquals(Arrival.NORTH, Arrival.nearest(-150));
        assertEquals(Arrival.EAST, Arrival.nearest(270));
        assertEquals(Arrival.EAST, Arrival.nearest(-810));
        assertEquals(Arrival.SOUTH, Arrival.nearest(720));
        assertEquals(Arrival.NORTH, Arrival.nearest(540));
        assertThrows(IllegalArgumentException.class, () -> Arrival.nearest(Float.NaN));
    }

    @Test void snapsAtHalfQuadrants() {
        assertEquals(Arrival.SOUTH, Arrival.nearest(44.999f));
        assertEquals(Arrival.WEST, Arrival.nearest(45f));
        assertEquals(Arrival.NORTH, Arrival.nearest(135f));
        assertEquals(Arrival.EAST, Arrival.nearest(-135f));
        assertEquals(Arrival.SOUTH, Arrival.nearest(-45f));
        for (int angle=-1440;angle<=1440;angle++) {
            float snapped=Arrival.nearest(angle).yaw;
            assertEquals(0f,Math.abs(snapped % 90f));
            assertTrue(Math.abs(Math.IEEEremainder(angle-snapped,360))<=45);
        }
    }
}
