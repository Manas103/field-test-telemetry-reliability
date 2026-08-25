package com.manas.telemetryreliability.reliability;

/**
 * The three reliability rules this project evaluates over a per-machine,
 * per-signal CAN-bus timeline. Each is a small, realistic proxy for a
 * genuine field-test failure mode, not a claim about a real John Deere
 * diagnostic rule set; see the README's honest framing section.
 */
public enum ReliabilityRuleType {
    /** A signal pinned outside its physical range for N consecutive samples,
     * e.g. a stuck sensor or a jammed actuator. */
    STUCK_OUT_OF_RANGE,
    /** A gap between consecutive samples on one (machine, run, signal)
     * timeline exceeding the sampling cadence by a wide margin, e.g. a
     * dropped CAN segment or a machine that drove out of logger range. */
    DROPOUT_GAP,
    /** A single-sample jump inconsistent with the signal's physical
     * rate-of-change limit, e.g. an RPM value no real engine's inertia
     * could produce in one sampling interval, indicating a corrupted or
     * glitched reading rather than a real transient. */
    RATE_OF_CHANGE_SPIKE
}
