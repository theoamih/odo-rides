package com.odorides.trip;

import java.util.Objects;

/** A single trip from the logs. Fares are in pesewas. */
public record Trip(String driverId, String tripId, TripType type, long farePesewas) {

    public Trip {
        Objects.requireNonNull(driverId, "driverId");
        Objects.requireNonNull(tripId, "tripId");
        Objects.requireNonNull(type, "type");
    }
}
