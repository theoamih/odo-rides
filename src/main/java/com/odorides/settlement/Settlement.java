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
 */
public record Settlement(Map<String, Long> earningsByDriver, long poolFares, Set<String> poolNotes) {

    // How much of each fare the driver keeps.
    static final int STANDARD_DRIVER_SHARE_PERCENT = 80;
    static final int POOL_DRIVER_SHARE_PERCENT = 70;
    private static final int WHOLE_PERCENT = 100;

    /** Nothing settled yet. The starting point when adding up files. */
    public static final Settlement EMPTY = new Settlement(Map.of(), 0, Set.of());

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
            earnings.merge(trip.driverId(), driverShare(trip), Long::sum);
            if (trip.type() == TripType.POOL) {
                poolFares += trip.farePesewas();
                notes.add("Pool trip " + trip.tripId() + " for " + trip.driverId() + ": fare "
                        + trip.farePesewas() + ", driver share " + POOL_DRIVER_SHARE_PERCENT + "%");
            }
        }
        return new Settlement(earnings, poolFares, notes);
    }

    /** This settlement and another one added together, such as two files' worth of trips. */
    public Settlement plus(Settlement other) {
        Map<String, Long> earnings = new HashMap<>(earningsByDriver);
        other.earningsByDriver.forEach((driver, amount) -> earnings.merge(driver, amount, Long::sum));
        Set<String> notes = new HashSet<>(poolNotes);
        notes.addAll(other.poolNotes);
        return new Settlement(earnings, poolFares + other.poolFares, notes);
    }

    /** Everything owed to all drivers together. */
    public long totalEarnings() {
        long total = 0;
        for (long amount : earningsByDriver.values()) {
            total += amount;
        }
        return total;
    }

    // The driver's cut of one trip, rounded down per trip like the original job.
    // This is a switch expression on purpose: add DELIVERY to TripType and this won't
    // compile until someone decides what delivery drivers keep.
    static long driverShare(Trip trip) {
        int percent = switch (trip.type()) {
            case STANDARD -> STANDARD_DRIVER_SHARE_PERCENT;
            case POOL -> POOL_DRIVER_SHARE_PERCENT;
        };
        return trip.farePesewas() * percent / WHOLE_PERCENT;
    }
}
