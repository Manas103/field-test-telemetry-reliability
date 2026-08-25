package com.manas.telemetryreliability.reliability;

import com.manas.telemetryreliability.model.SignalRecord;
import com.manas.telemetryreliability.model.SignalType;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/**
 * A deliberately slow, deliberately independent reimplementation of
 * {@link ReliabilityDetector}, diffed exactly against it by
 * {@code ReferenceOracleDiffTest}. It shares no data structure and no
 * helper method with the real detector: bucket discovery is a linear
 * {@code List.contains} scan instead of a {@code HashMap}, each
 * (machine, run, signal) timeline is rebuilt from a fresh full linear
 * filter over the entire input instead of a single shared grouping pass,
 * sorting is a hand-written insertion sort instead of
 * {@code Comparator}-based {@code List.sort}, and the three rules run as
 * three completely separate passes over each timeline instead of one
 * combined pass.
 */
public final class ReferenceOracleDetector {

    public static List<ReliabilityEvent> detect(List<SignalRecord> records) {
        List<String> machineIds = new ArrayList<>();
        List<String> testRunIds = new ArrayList<>();
        List<SignalType> signalIds = new ArrayList<>();
        List<String> keysSeen = new ArrayList<>();

        for (SignalRecord record : records) {
            String key = record.machineId() + "#" + record.testRunId() + "#" + record.signalId();
            if (!keysSeen.contains(key)) {
                keysSeen.add(key);
                machineIds.add(record.machineId());
                testRunIds.add(record.testRunId());
                signalIds.add(record.signalId());
            }
        }

        List<ReliabilityEvent> events = new ArrayList<>();
        for (int k = 0; k < keysSeen.size(); k++) {
            String machineId = machineIds.get(k);
            String testRunId = testRunIds.get(k);
            SignalType signalId = signalIds.get(k);
            List<SignalRecord> timeline = filterAndSort(records, machineId, testRunId, signalId);

            events.addAll(detectStuckOutOfRange(timeline, machineId, testRunId, signalId));
            events.addAll(detectDropoutGaps(timeline, machineId, testRunId, signalId));
            events.addAll(detectRateSpikes(timeline, machineId, testRunId, signalId));
        }
        return events;
    }

    private static List<SignalRecord> filterAndSort(List<SignalRecord> records, String machineId, String testRunId, SignalType signalId) {
        List<SignalRecord> matched = new ArrayList<>();
        for (SignalRecord record : records) {
            if (record.machineId().equals(machineId) && record.testRunId().equals(testRunId) && record.signalId() == signalId) {
                matched.add(record);
            }
        }
        // Hand-written insertion sort, deliberately not Collections.sort/Comparator,
        // to keep this oracle structurally independent of the real detector.
        for (int i = 1; i < matched.size(); i++) {
            SignalRecord toInsert = matched.get(i);
            int j = i - 1;
            while (j >= 0 && isAfter(matched.get(j), toInsert)) {
                matched.set(j + 1, matched.get(j));
                j--;
            }
            matched.set(j + 1, toInsert);
        }
        return matched;
    }

    private static boolean isAfter(SignalRecord a, SignalRecord b) {
        int cmp = a.timestamp().compareTo(b.timestamp());
        if (cmp != 0) {
            return cmp > 0;
        }
        return a.messageId().compareTo(b.messageId()) > 0;
    }

    private static List<ReliabilityEvent> detectStuckOutOfRange(List<SignalRecord> timeline, String machineId, String testRunId, SignalType signalId) {
        SignalLimits limits = SignalLimits.of(signalId);
        List<ReliabilityEvent> events = new ArrayList<>();
        int i = 0;
        while (i < timeline.size()) {
            if (outOfRange(timeline.get(i), limits)) {
                int start = i;
                int j = i;
                while (j < timeline.size() && outOfRange(timeline.get(j), limits)) {
                    j++;
                }
                int length = j - start;
                if (length >= limits.stuckOutOfRangeConsecutiveCount()) {
                    List<String> ids = new ArrayList<>();
                    for (int m = start; m < j; m++) {
                        ids.add(timeline.get(m).messageId());
                    }
                    events.add(new ReliabilityEvent(ReliabilityRuleType.STUCK_OUT_OF_RANGE, machineId, testRunId, signalId,
                            ids, length + " consecutive samples outside the safe range ["
                            + limits.safeMin() + ", " + limits.safeMax() + "]"));
                }
                i = j;
            } else {
                i++;
            }
        }
        return events;
    }

    private static List<ReliabilityEvent> detectDropoutGaps(List<SignalRecord> timeline, String machineId, String testRunId, SignalType signalId) {
        SignalLimits limits = SignalLimits.of(signalId);
        List<ReliabilityEvent> events = new ArrayList<>();
        for (int i = 0; i + 1 < timeline.size(); i++) {
            SignalRecord before = timeline.get(i);
            SignalRecord after = timeline.get(i + 1);
            long gapSeconds = Duration.between(before.timestamp(), after.timestamp()).getSeconds();
            if (gapSeconds > limits.dropoutThresholdSeconds()) {
                events.add(new ReliabilityEvent(ReliabilityRuleType.DROPOUT_GAP, machineId, testRunId, signalId,
                        List.of(before.messageId(), after.messageId()),
                        "gap of " + gapSeconds + "s between consecutive samples exceeds the "
                                + limits.dropoutThresholdSeconds() + "s dropout threshold"));
            }
        }
        return events;
    }

    private static List<ReliabilityEvent> detectRateSpikes(List<SignalRecord> timeline, String machineId, String testRunId, SignalType signalId) {
        SignalLimits limits = SignalLimits.of(signalId);
        List<ReliabilityEvent> events = new ArrayList<>();
        for (int i = 0; i + 1 < timeline.size(); i++) {
            SignalRecord a = timeline.get(i);
            SignalRecord b = timeline.get(i + 1);
            double delta = Math.abs(b.value() - a.value());
            if (delta > limits.rateSpikeThreshold()) {
                events.add(new ReliabilityEvent(ReliabilityRuleType.RATE_OF_CHANGE_SPIKE, machineId, testRunId, signalId,
                        List.of(a.messageId(), b.messageId()),
                        "single-sample change of " + delta + " exceeds the rate-of-change threshold of "
                                + limits.rateSpikeThreshold()));
            }
        }
        return events;
    }

    private static boolean outOfRange(SignalRecord record, SignalLimits limits) {
        return record.value() < limits.safeMin() || record.value() > limits.safeMax();
    }

    private ReferenceOracleDetector() {
    }
}
