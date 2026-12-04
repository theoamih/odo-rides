package com.odorides.settlement;

import com.odorides.trip.Trip;
import com.odorides.trip.TripType;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class SettlementTest {

    private static Trip standard(String driver, long fare) {
        return new Trip(driver, "T-" + driver + "-" + fare, TripType.STANDARD, fare);
    }

    private static Trip pool(String driver, String tripId, long fare) {
        return new Trip(driver, tripId, TripType.POOL, fare);
    }

    @Test
    void standardDriverKeeps80Percent() {
        Settlement day = Settlement.of(List.of(standard("DRIVER_01", 1000)));

        assertEquals(Map.of("DRIVER_01", 800L), day.earningsByDriver());
        assertEquals(0, day.poolFares());
        assertEquals(Set.of(), day.poolNotes());
    }

    @Test
    void poolDriverKeeps70PercentAndTheTripIsNoted() {
        Settlement day = Settlement.of(List.of(pool("DRIVER_02", "T001-09", 1000)));

        assertEquals(Map.of("DRIVER_02", 700L), day.earningsByDriver());
        assertEquals(1000, day.poolFares());
        assertEquals(Set.of("Pool trip T001-09 for DRIVER_02: fare 1000, driver share 70%"), day.poolNotes());
    }

    @Test
    void eachTripIsRoundedDownOnItsOwn() {
        // 80% of 1 pesewa is 0.8, which rounds down to 0. Two such trips pay 0,
        // not the 1 you'd get by rounding 1.6 once at the end. That's how the original job paid.
        Settlement day = Settlement.of(List.of(standard("DRIVER_01", 1), standard("DRIVER_01", 1)));

        assertEquals(0, day.totalEarnings());
    }

    @Test
    void combineAddsEverythingUp() {
        Settlement first = Settlement.of(List.of(standard("DRIVER_01", 1000), pool("DRIVER_02", "T001-01", 2000)));
        Settlement second = Settlement.of(List.of(standard("DRIVER_01", 500), pool("DRIVER_02", "T002-01", 1000)));

        Settlement day = Settlement.combine(List.of(first, second));

        assertEquals(Map.of("DRIVER_01", 1200L, "DRIVER_02", 2100L), day.earningsByDriver());
        assertEquals(3000, day.poolFares());
        assertEquals(2, day.poolNotes().size());
        assertEquals(3300, day.totalEarnings());
    }

    @Test
    void cannotBeChangedAfterItIsMade() {
        Map<String, Long> earnings = new HashMap<>(Map.of("DRIVER_01", 800L));
        Settlement day = new Settlement(earnings, 0, Set.of());

        earnings.put("DRIVER_01", 999_999L); // changing the map we passed in...
        assertEquals(800L, day.earningsByDriver().get("DRIVER_01")); // ...doesn't change the settlement

        assertThrows(UnsupportedOperationException.class, () -> day.earningsByDriver().put("DRIVER_02", 1L));
        assertThrows(UnsupportedOperationException.class, () -> day.poolNotes().add("made up"));
    }

    @Test
    void aFareTooBigToMultiplyFailsInsteadOfWrappingRound() {
        assertThrows(ArithmeticException.class,
                () -> Settlement.of(List.of(standard("DRIVER_01", Long.MAX_VALUE / 10))));
    }
}
