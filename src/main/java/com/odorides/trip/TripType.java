package com.odorides.trip;

/**
 * The kinds of trip we settle. How each one is paid lives in the settlement code,
 * in a switch that won't compile until every type here is handled.
 */
public enum TripType {
    STANDARD,
    POOL
}
