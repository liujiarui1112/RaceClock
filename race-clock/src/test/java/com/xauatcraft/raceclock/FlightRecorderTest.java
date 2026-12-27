package com.xauatcraft.raceclock;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FlightRecorderTest {
    @Test void canonicalOfflineIdAcceptsMixedCase() {
        String id = "4bc739f2-b5E5-4ea7-8cc7-01e46287b38a";
        assertEquals(UUID.fromString(id), FlightRecorder.parseUuid(id));
    }

    @Test void malformedIdsCannotBeExpandedOrTruncated() {
        assertNull(FlightRecorder.parseUuid("1-2-3-4-5"));
        assertNull(FlightRecorder.parseUuid("4bc739f2-b5e5-4ea7-8cc7-01e46287b38x"));
        assertNull(FlightRecorder.parseUuid("4bc739f2-b5e5-4ea7-8cc7-01e46287b38a0"));
        assertNull(FlightRecorder.parseUuid("RaceTesterB"));
    }
}
