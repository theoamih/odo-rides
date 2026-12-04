package com.odorides.settlement;

import com.odorides.trip.Trip;
import com.odorides.trip.TripType;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * What a set of trips comes to: each driver's earnings, the pool fares collected, and one
 * settlement note per pool trip. All amounts are in pesewas.
 *
 * <p>It can't be changed once made, so a finished result can be handed from a worker thread
 * to the coordinator without any locking.
 *
 * <p>Money is added with Math.addExact and multiplied with Math.multiplyExact. If a total ever
 * got too big for a long, that throws an ArithmeticException instead of quietly wrapping round
 * to a wrong number.
 */
public record Settlement(Map<String, Long> earningsByDriver, long poolFares, Set<String> poolNotes) {

    // How much of each fare the driver keeps.
    private static final int STANDARD_DRIVER_SHARE_PERCENT = 80;
    private static final int POOL_DRIVER_SHARE_PERCENT = 70;
    private static final int WHOLE_PERCENT = 100;

    public Settlement {
        // Take our own unmodifiable copies, so nobody can change a result after it's made.
        earningsByDriver = Map.copyOf(earningsByDriver);
        poolNotes = Set.copyOf(poolNotes);
    }

    /** Settles a list of trips, for example everything in one log file. */
    public static Settlement of(List<Trip> trips) {
        // Plain HashMap and HashSet are fine here: only the thread calling this ever sees them.
        Map<String, Long> earnings = new HashMap<>();
        long poolFares = 0;
        Set<String> notes = new HashSet<>();

        for (Trip trip : trips) {
            earnings.merge(trip.driverId(), driverShare(trip), Math::addExact);

            if (goesInPoolReport(trip.type())) {
                poolFares = Math.addExact(poolFares, trip.farePesewas());
                notes.add("Pool trip " + trip.tripId() + " for " + trip.driverId() + ": fare "
                        + trip.farePesewas() + ", driver share " + POOL_DRIVER_SHARE_PERCENT + "%");
            }
        }
        return new Settlement(earnings, poolFares, notes);
    }

    /** Several settlements added together, such as every file's result for the day. */
    public static Settlement combine(List<Settlement> parts) {
        // Add everything up in plain collections first, then make one Settlement at the end,
        // rather than copying the running total again for every file.
        Map<String, Long> earnings = new HashMap<>();
        long poolFares = 0;
        Set<String> notes = new HashSet<>();

        for (Settlement part : parts) {
            part.earningsByDriver.forEach((driver, amount) -> earnings.merge(driver, amount, Math::addExact));
            poolFares = Math.addExact(poolFares, part.poolFares);
            notes.addAll(part.poolNotes);
        }
        return new Settlement(earnings, poolFares, notes);
    }

    /** Everything owed to all drivers together. */
    public long totalEarnings() {
        long total = 0;

        for (long amount : earningsByDriver.values()) {
            total = Math.addExact(total, amount);
        }
        return total;
    }

    // The driver's cut of one trip, rounded down per trip like the original job.
    // This is a switch expression on purpose: add DELIVERY to TripType and this won't
    // compile until someone decides what delivery drivers keep.
    private static long driverShare(Trip trip) {
        int percent = switch (trip.type()) {
            case STANDARD -> STANDARD_DRIVER_SHARE_PERCENT;
            case POOL -> POOL_DRIVER_SHARE_PERCENT;
        };
        return Math.multiplyExact(trip.farePesewas(), percent) / WHOLE_PERCENT;
    }

    // Whether a trip's fare is added to the pool fares and gets a pool note.
    // A switch rather than "type == POOL" for the same reason as above: a new trip type
    // won't compile until someone decides whether it belongs in the pool report.
    private static boolean goesInPoolReport(TripType type) {
        return switch (type) {
            case STANDARD -> false;
            case POOL -> true;
        };
    }
}
