package com.odorides.trip;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class TripTest {

    @Test
    void keepsWhatItWasGiven() {
        Trip trip = new Trip("DRIVER_01", "T001-01", TripType.POOL, 2500);

        assertEquals("DRIVER_01", trip.driverId());
        assertEquals("T001-01", trip.tripId());
        assertEquals(TripType.POOL, trip.type());
        assertEquals(2500, trip.farePesewas());
    }

    @Test
    void aZeroFareIsAllowed() {
        assertEquals(0, new Trip("DRIVER_01", "T001-01", TripType.STANDARD, 0).farePesewas());
    }

    @Test
    void refusesANegativeFare() {
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> new Trip("DRIVER_01", "T001-01", TripType.STANDARD, -5000));
        assertEquals("fare is negative: -5000", e.getMessage());
    }

    @Test
    void refusesBlankIds() {
        assertEquals("driver id is blank", assertThrows(IllegalArgumentException.class,
                () -> new Trip(" ", "T001-01", TripType.STANDARD, 100)).getMessage());
        assertEquals("trip id is blank", assertThrows(IllegalArgumentException.class,
                () -> new Trip("DRIVER_01", "", TripType.STANDARD, 100)).getMessage());
    }

    @Test
    void refusesMissingValues() {
        assertEquals("driverId", assertThrows(NullPointerException.class,
                () -> new Trip(null, "T001-01", TripType.STANDARD, 100)).getMessage());
        assertEquals("tripId", assertThrows(NullPointerException.class,
                () -> new Trip("DRIVER_01", null, TripType.STANDARD, 100)).getMessage());
        assertEquals("type", assertThrows(NullPointerException.class,
                () -> new Trip("DRIVER_01", "T001-01", null, 100)).getMessage());
    }
}
