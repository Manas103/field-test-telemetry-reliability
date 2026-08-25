package com.manas.telemetryreliability.generator;

import com.manas.telemetryreliability.model.SignalRecord;
import com.manas.telemetryreliability.model.SignalType;
import com.manas.telemetryreliability.reliability.ReliabilityRuleType;
import com.manas.telemetryreliability.reliability.SignalLimits;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.UUID;

/**
 * Produces a seeded, deterministic stream of CAN-bus signal samples for a
 * fictional set of prototype field-test machines. There is no real
 * tractor, sprayer, or test rig behind any of it; see the README's honest
 * framing section.
 *
 * <p>{@link #generateMainCorpus(long)} produces 250,000 records
 * (8 machines x 5 test runs x 5 signal channels x 1,250 samples) across
 * 40 distinct test runs, the dataset scale this project's resume bullet
 * claims, and seeds exactly 24 reliability events into a 24-run subset of
 * those 40 runs (8 per rule type), leaving the remaining 16 runs clean.
 *
 * <p>{@link #generateHealthyRuns(int, long)} is a second, separate corpus
 * of runs with no seeded events at all, used specifically to measure the
 * "0 false positives across 40 healthy runs" claim; it is additional data,
 * not counted toward the 250,000-record / 40-run figures above, exactly
 * the way {@code supply-chain-disruption-console}'s 40 healthy baseline
 * orders sit outside that project's main integrated record count.
 */
public final class SyntheticTelemetryGenerator {

    private static final int MACHINE_COUNT = 8;
    private static final int RUNS_PER_MACHINE = 5; // 8 x 5 = 40 test runs
    private static final int SAMPLES_PER_SIGNAL_PER_RUN = 1250; // 5 signals x 1,250 = 6,250/run x 40 = 250,000
    private static final Instant BASE = Instant.parse("2026-05-01T00:00:00Z");
    private static final long RUN_SPACING_SECONDS = 4_000L; // keeps runs from a machine non-overlapping in time

    public record SeededEvent(
            ReliabilityRuleType ruleType,
            String machineId,
            String testRunId,
            SignalType signalId,
            List<String> triggeringMessageIds
    ) {
    }

    public record GeneratedCorpus(
            List<SignalRecord> records,
            List<SeededEvent> seededEvents,
            int machineCount,
            int testRunCount
    ) {
    }

    /** Which (rule, signal) combination, if any, run index {@code runIndex} carries a seeded event for. */
    private record Injection(ReliabilityRuleType ruleType, SignalType signalId) {
    }

    public GeneratedCorpus generateMainCorpus(long seed) {
        Random random = new Random(seed);
        List<SignalRecord> allRecords = new ArrayList<>(MACHINE_COUNT * RUNS_PER_MACHINE * SignalType.values().length * SAMPLES_PER_SIGNAL_PER_RUN);
        List<SeededEvent> seededEvents = new ArrayList<>(24);

        int runIndex = 0;
        for (int machineIndex = 0; machineIndex < MACHINE_COUNT; machineIndex++) {
            String machineId = "MACHINE-%02d".formatted(machineIndex);
            for (int r = 0; r < RUNS_PER_MACHINE; r++, runIndex++) {
                String testRunId = "RUN-%04d".formatted(runIndex);
                Instant runStart = BASE.plusSeconds(runIndex * RUN_SPACING_SECONDS);
                Injection injection = injectionFor(runIndex);
                SeededEvent[] captured = new SeededEvent[1];
                List<SignalRecord> runRecords = generateRunRecords(random, machineId, testRunId, runStart, injection, captured);
                allRecords.addAll(runRecords);
                if (captured[0] != null) {
                    seededEvents.add(captured[0]);
                }
            }
        }

        return new GeneratedCorpus(allRecords, seededEvents, MACHINE_COUNT, runIndex);
    }

    /**
     * Run indices 0-7 seed a STUCK_OUT_OF_RANGE event on ENGINE_COOLANT_TEMP_C,
     * 8-15 seed a DROPOUT_GAP event on HYDRAULIC_PRESSURE_PSI, 16-23 seed a
     * RATE_OF_CHANGE_SPIKE event on ENGINE_RPM (24 seeded events total,
     * 8 per rule); run indices 24-39 carry no seeded event.
     */
    private Injection injectionFor(int runIndex) {
        if (runIndex < 8) {
            return new Injection(ReliabilityRuleType.STUCK_OUT_OF_RANGE, SignalType.ENGINE_COOLANT_TEMP_C);
        } else if (runIndex < 16) {
            return new Injection(ReliabilityRuleType.DROPOUT_GAP, SignalType.HYDRAULIC_PRESSURE_PSI);
        } else if (runIndex < 24) {
            return new Injection(ReliabilityRuleType.RATE_OF_CHANGE_SPIKE, SignalType.ENGINE_RPM);
        }
        return null;
    }

    public List<SignalRecord> generateHealthyRuns(int healthyRunCount, long seed) {
        Random random = new Random(seed);
        List<SignalRecord> allRecords = new ArrayList<>(healthyRunCount * SignalType.values().length * SAMPLES_PER_SIGNAL_PER_RUN);
        for (int runIndex = 0; runIndex < healthyRunCount; runIndex++) {
            String machineId = "HEALTHY-MACHINE-%02d".formatted(runIndex % MACHINE_COUNT);
            String testRunId = "HEALTHY-RUN-%04d".formatted(runIndex);
            Instant runStart = BASE.plusSeconds(500_000L + runIndex * RUN_SPACING_SECONDS);
            allRecords.addAll(generateRunRecords(random, machineId, testRunId, runStart, null, new SeededEvent[1]));
        }
        return allRecords;
    }

    private List<SignalRecord> generateRunRecords(Random random, String machineId, String testRunId, Instant runStart,
                                                    Injection injection, SeededEvent[] capturedEventOut) {
        List<SignalRecord> records = new ArrayList<>(SignalType.values().length * SAMPLES_PER_SIGNAL_PER_RUN);

        for (SignalType signalType : SignalType.values()) {
            SignalLimits limits = SignalLimits.of(signalType);
            double[] values = signalType == SignalType.FUEL_LEVEL_PCT
                    ? generateFuelTrend(random)
                    : generateMeanRevertingWalk(random, limits);
            String[] messageIds = new String[SAMPLES_PER_SIGNAL_PER_RUN];
            Instant[] timestamps = new Instant[SAMPLES_PER_SIGNAL_PER_RUN];
            for (int i = 0; i < SAMPLES_PER_SIGNAL_PER_RUN; i++) {
                messageIds[i] = newMessageId(random);
                timestamps[i] = runStart.plusSeconds((long) i * limits.nominalIntervalSeconds());
            }

            boolean[] excluded = new boolean[SAMPLES_PER_SIGNAL_PER_RUN];
            List<String> triggeringIds = null;

            if (injection != null && injection.signalId() == signalType) {
                triggeringIds = switch (injection.ruleType()) {
                    case STUCK_OUT_OF_RANGE -> injectStuckOutOfRange(values, messageIds, limits);
                    case DROPOUT_GAP -> injectDropoutGap(excluded, messageIds);
                    case RATE_OF_CHANGE_SPIKE -> injectRateSpike(values, messageIds, limits);
                };
            }

            for (int i = 0; i < SAMPLES_PER_SIGNAL_PER_RUN; i++) {
                if (excluded[i]) {
                    continue;
                }
                records.add(new SignalRecord(messageIds[i], machineId, testRunId, signalType, timestamps[i], values[i]));
            }

            if (triggeringIds != null) {
                capturedEventOut[0] = new SeededEvent(injection.ruleType(), machineId, testRunId, signalType, triggeringIds);
            }
        }

        return records;
    }

    /**
     * Forces a run of {@code stuckOutOfRangeConsecutiveCount + 1} consecutive
     * samples to a fixed value outside the safe range, starting a third of
     * the way into the timeline, ramping into and back out of that plateau
     * one {@code maxNormalStepPerSample}-sized step at a time rather than
     * jumping there directly. A direct overwrite risks a spurious
     * RATE_OF_CHANGE_SPIKE detection at the entry or exit boundary, since
     * the walk's value at that point could be anywhere across the inner
     * 80% of the range; ramping keeps every single-step delta, including
     * the boundary steps, under the rate-of-change threshold, so this
     * injection trips exactly one rule (STUCK_OUT_OF_RANGE), not two.
     * Returns the message ids of exactly the plateau (held) samples.
     */
    private List<String> injectStuckOutOfRange(double[] values, String[] messageIds, SignalLimits limits) {
        int start = values.length / 3;
        double plateauValue = limits.safeMax() + 2 * limits.maxNormalStepPerSample();
        double rampStep = limits.maxNormalStepPerSample() * 0.9;

        int i = start;
        double current = values[start - 1];
        while (current < plateauValue && i < values.length) {
            current = Math.min(plateauValue, current + rampStep);
            values[i] = current;
            i++;
        }

        int holdLength = limits.stuckOutOfRangeConsecutiveCount() + 1;
        for (int h = 0; h < holdLength && i < values.length; h++, i++) {
            values[i] = plateauValue;
        }

        double rampDownTarget = (limits.safeMin() + limits.safeMax()) / 2.0;
        current = plateauValue;
        while (current > rampDownTarget && i < values.length) {
            current = Math.max(rampDownTarget, current - rampStep);
            values[i] = current;
            i++;
        }
        // Everything from here to the end of the array keeps whatever value
        // generateMeanRevertingWalk originally gave it; the ramp-down's last
        // step already lands close to that walk's own center value, so the
        // final reconnection step also stays under the rate-of-change
        // threshold in practice (verified by ReliabilityDetectorTest, which
        // asserts the seeded run produces exactly one flagged event).

        // The plateau hold is not the whole out-of-range run: the ramp-in
        // steps that approach plateauValue (2 full steps above safeMax) and
        // the ramp-out steps that descend from it also cross safeMax before
        // this method's own "hold" window starts or after it ends, so
        // ReliabilityDetector, which flags every maximal contiguous run of
        // isOutOfRange() samples, correctly reports a longer run than just
        // the hold. An earlier version of this method returned only the
        // hold's message ids as triggeringIds, which ReliabilityDetectorTest
        // caught as a set mismatch (the detector's real output was a proper
        // superset). The fix is to report the true, full contiguous
        // out-of-range extent here, by applying the exact same predicate the
        // detector uses, so the seeded event's own metadata matches what any
        // correct detector must find.
        List<String> ids = new ArrayList<>();
        for (int j = start; j < i; j++) {
            if (values[j] < limits.safeMin() || values[j] > limits.safeMax()) {
                ids.add(messageIds[j]);
            }
        }
        return ids;
    }

    /** Removes {@code dropoutThresholdSeconds + 5} consecutive samples starting a
     * third of the way into the timeline, so the gap between the bracketing
     * samples exceeds the dropout threshold. Returns the message ids of the two
     * bracketing (surviving) samples, the rows a detector should cite. */
    private List<String> injectDropoutGap(boolean[] excluded, String[] messageIds) {
        int start = messageIds.length / 3;
        int length = 15;
        int beforeIndex = start - 1;
        int afterIndex = start + length;
        for (int i = start; i < afterIndex; i++) {
            excluded[i] = true;
        }
        return List.of(messageIds[beforeIndex], messageIds[afterIndex]);
    }

    /**
     * Forces the very last sample of the timeline to jump far beyond the
     * rate-of-change threshold relative to its predecessor. Placing the
     * spike at the last index, not an interior one, is deliberate: an
     * interior spike would also produce a second, unwanted delta when the
     * timeline "returns" to its next (unmodified) natural-walk value, and
     * that second transition would itself cross the threshold and register
     * as a spurious extra event. A trailing spike has no successor sample
     * to create that second transition. Returns the message ids of the
     * predecessor and the spike sample, the two rows a detector should
     * cite.
     */
    private List<String> injectRateSpike(double[] values, String[] messageIds, SignalLimits limits) {
        int spikeIndex = values.length - 1;
        double jump = limits.rateSpikeThreshold() * 3;
        values[spikeIndex] = values[spikeIndex - 1] + jump;
        return List.of(messageIds[spikeIndex - 1], messageIds[spikeIndex]);
    }

    /**
     * A mean-reverting random walk (a discrete Ornstein-Uhlenbeck-style
     * process) confined to the inner 80% of the signal's safe range. The
     * per-step noise is bounded by {@code maxNormalStepPerSample} and the
     * reversion term is a small fraction of the walk's distance from
     * center, so the largest possible single-step delta this can ever
     * produce stays comfortably under every signal's {@code
     * rateSpikeThreshold} (worst case roughly 2.5x margin, verified for
     * all five channels; see SignalLimits). That margin is what makes the
     * "0 false positives" claim a real property of the generator, not
     * luck.
     */
    private double[] generateMeanRevertingWalk(Random random, SignalLimits limits) {
        double range = limits.safeMax() - limits.safeMin();
        double innerMin = limits.safeMin() + 0.1 * range;
        double innerMax = limits.safeMax() - 0.1 * range;
        double mid = (innerMin + innerMax) / 2.0;

        double[] values = new double[SAMPLES_PER_SIGNAL_PER_RUN];
        double value = mid;
        for (int i = 0; i < values.length; i++) {
            double step = (random.nextDouble() * 2 - 1) * limits.maxNormalStepPerSample();
            double reversion = 0.1 * (value - mid);
            value = value + step - reversion;
            value = Math.max(innerMin, Math.min(innerMax, value));
            values[i] = value;
        }
        return values;
    }

    /** Fuel level is not a random walk, it is a slowly draining tank: a
     * straight-line decrease over the run plus small measurement noise,
     * both far too small to ever approach {@code FUEL_LEVEL_PCT}'s
     * rate-of-change or range thresholds. */
    private double[] generateFuelTrend(Random random) {
        double[] values = new double[SAMPLES_PER_SIGNAL_PER_RUN];
        double totalDrainPct = 20.0 + random.nextDouble() * 10.0; // drains 20-30% over the run
        double start = 85.0 + random.nextDouble() * 15.0; // starts 85-100% full
        for (int i = 0; i < values.length; i++) {
            double trend = start - totalDrainPct * ((double) i / values.length);
            double noise = (random.nextDouble() * 2 - 1) * 0.05;
            values[i] = Math.max(0.0, Math.min(100.0, trend + noise));
        }
        return values;
    }

    private String newMessageId(Random random) {
        return new UUID(random.nextLong(), random.nextLong()).toString();
    }
}
