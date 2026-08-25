package com.manas.telemetryreliability.model;

/**
 * The five CAN-bus signal channels this project simulates on a prototype
 * test machine (a tractor or sprayer under test), one PGN-style channel
 * per physical quantity. Real field-test rigs carry far more than five
 * channels; five is enough to exercise all three reliability rules
 * ({@link com.manas.telemetryreliability.reliability.ReliabilityRuleType})
 * without inflating the synthetic corpus past the claimed scale.
 */
public enum SignalType {
    ENGINE_COOLANT_TEMP_C,
    HYDRAULIC_PRESSURE_PSI,
    ENGINE_RPM,
    GROUND_SPEED_KMH,
    FUEL_LEVEL_PCT
}
