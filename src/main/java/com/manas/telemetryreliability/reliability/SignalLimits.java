package com.manas.telemetryreliability.reliability;

import com.manas.telemetryreliability.model.SignalType;

import java.util.EnumMap;
import java.util.Map;

/**
 * Physical limits per CAN-bus channel, shared by the synthetic generator
 * (which keeps normal random-walk data safely inside these bounds, with a
 * wide margin, so a healthy run cannot randomly trip a rule) and both
 * reliability detectors (which apply exactly these bounds to decide what
 * counts as a violation). Numbers are stated as engineering-plausible for
 * a diesel-powered prototype field machine, not measured from a real one;
 * see the README's honest framing section.
 *
 * @param safeMin                       inclusive lower bound of the physical/safe range
 * @param safeMax                       inclusive upper bound of the physical/safe range
 * @param maxNormalStepPerSample        the largest per-sample change the generator will ever produce under normal conditions
 * @param rateSpikeThreshold            a per-sample |delta| above this is flagged RATE_OF_CHANGE_SPIKE (always well above maxNormalStepPerSample)
 * @param nominalIntervalSeconds        the sampling cadence this channel is logged at
 * @param dropoutThresholdSeconds       a gap between consecutive samples above this is flagged DROPOUT_GAP
 * @param stuckOutOfRangeConsecutiveCount number of consecutive out-of-range samples required to flag STUCK_OUT_OF_RANGE
 */
public record SignalLimits(
        double safeMin,
        double safeMax,
        double maxNormalStepPerSample,
        double rateSpikeThreshold,
        int nominalIntervalSeconds,
        int dropoutThresholdSeconds,
        int stuckOutOfRangeConsecutiveCount
) {

    private static final Map<SignalType, SignalLimits> LIMITS = new EnumMap<>(SignalType.class);

    static {
        LIMITS.put(SignalType.ENGINE_COOLANT_TEMP_C, new SignalLimits(60, 110, 1.5, 8, 1, 10, 6));
        LIMITS.put(SignalType.HYDRAULIC_PRESSURE_PSI, new SignalLimits(1500, 3000, 25, 140, 1, 10, 6));
        LIMITS.put(SignalType.ENGINE_RPM, new SignalLimits(600, 2600, 120, 500, 1, 10, 6));
        LIMITS.put(SignalType.GROUND_SPEED_KMH, new SignalLimits(-2, 40, 3, 15, 1, 10, 6));
        LIMITS.put(SignalType.FUEL_LEVEL_PCT, new SignalLimits(0, 100, 0.5, 3, 1, 10, 6));
    }

    public static SignalLimits of(SignalType signalType) {
        SignalLimits limits = LIMITS.get(signalType);
        if (limits == null) {
            throw new IllegalArgumentException("no SignalLimits registered for " + signalType);
        }
        return limits;
    }
}
