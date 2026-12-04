package com.odorides.trip;

import java.util.Objects;

/**
 * A single trip from the logs. Fares are in pesewas.
 *
 * <p>A trip with a blank id or a negative fare can't be settled, so it can't be made.
 */
public record Trip(String driverId, String tripId, TripType type, long farePesewas) {

    public Trip {
        Objects.requireNonNull(driverId, "driverId");
        Objects.requireNonNull(tripId, "tripId");
        Objects.requireNonNull(type, "type");

        if (driverId.isBlank()) {
            throw new IllegalArgumentException("driver id is blank");
        }
        if (tripId.isBlank()) {
            throw new IllegalArgumentException("trip id is blank");
        }
        if (farePesewas < 0) {
            throw new IllegalArgumentException("fare is negative: " + farePesewas);
        }
    }
}
