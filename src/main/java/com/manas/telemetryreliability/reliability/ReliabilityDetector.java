package com.manas.telemetryreliability.reliability;

import com.manas.telemetryreliability.model.SignalRecord;
import com.manas.telemetryreliability.model.SignalType;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The real, fast detector: one hash-grouping pass to bucket records by
 * (machineId, testRunId, signalId), then one sorted pass per bucket that
 * evaluates all three rules together. Diffed exactly against
 * {@link ReferenceOracleDetector}, a deliberately slower, independently
 * written implementation, by {@code ReferenceOracleDiffTest}.
 *
 * <p>Every flagged {@link ReliabilityEvent} names the exact message ids of
 * the triggering rows, not just a count, per the resume claim; see
 * {@link ReliabilityEvent#triggeringMessageIds()}.
 */
public final class ReliabilityDetector {

    public List<ReliabilityEvent> detect(List<SignalRecord> records) {
        Map<String, List<SignalRecord>> groups = new LinkedHashMap<>();
        for (SignalRecord record : records) {
            String key = groupKey(record.machineId(), record.testRunId(), record.signalId());
            groups.computeIfAbsent(key, k -> new ArrayList<>()).add(record);
        }

        List<ReliabilityEvent> events = new ArrayList<>();
        for (List<SignalRecord> group : groups.values()) {
            List<SignalRecord> timeline = new ArrayList<>(group);
            timeline.sort(Comparator.comparing(SignalRecord::timestamp).thenComparing(SignalRecord::messageId));
            events.addAll(detectForTimeline(timeline));
        }
        return events;
    }

    private List<ReliabilityEvent> detectForTimeline(List<SignalRecord> timeline) {
        List<ReliabilityEvent> events = new ArrayList<>();
        if (timeline.isEmpty()) {
            return events;
        }
        SignalType signalId = timeline.get(0).signalId();
        String machineId = timeline.get(0).machineId();
        String testRunId = timeline.get(0).testRunId();
        SignalLimits limits = SignalLimits.of(signalId);

        // STUCK_OUT_OF_RANGE: track the run of consecutive out-of-range
        // samples as we scan; flag once when the run ends (or at the end
        // of the timeline) if it met the minimum consecutive-count.
        int runStart = -1;
        for (int i = 0; i < timeline.size(); i++) {
            boolean outOfRange = isOutOfRange(timeline.get(i).value(), limits);
            if (outOfRange) {
                if (runStart == -1) {
                    runStart = i;
                }
            } else if (runStart != -1) {
                flagStuckRunIfLongEnough(timeline, runStart, i - 1, limits, machineId, testRunId, signalId, events);
                runStart = -1;
            }
        }
        if (runStart != -1) {
            flagStuckRunIfLongEnough(timeline, runStart, timeline.size() - 1, limits, machineId, testRunId, signalId, events);
        }

        // DROPOUT_GAP and RATE_OF_CHANGE_SPIKE: one pass over consecutive pairs.
        for (int i = 1; i < timeline.size(); i++) {
            SignalRecord prev = timeline.get(i - 1);
            SignalRecord curr = timeline.get(i);

            long gapSeconds = Duration.between(prev.timestamp(), curr.timestamp()).getSeconds();
            if (gapSeconds > limits.dropoutThresholdSeconds()) {
                events.add(new ReliabilityEvent(ReliabilityRuleType.DROPOUT_GAP, machineId, testRunId, signalId,
                        List.of(prev.messageId(), curr.messageId()),
                        "gap of " + gapSeconds + "s between consecutive samples exceeds the "
                                + limits.dropoutThresholdSeconds() + "s dropout threshold"));
            }

            double delta = Math.abs(curr.value() - prev.value());
            if (delta > limits.rateSpikeThreshold()) {
                events.add(new ReliabilityEvent(ReliabilityRuleType.RATE_OF_CHANGE_SPIKE, machineId, testRunId, signalId,
                        List.of(prev.messageId(), curr.messageId()),
                        "single-sample change of " + delta + " exceeds the rate-of-change threshold of "
                                + limits.rateSpikeThreshold()));
            }
        }

        return events;
    }

    private void flagStuckRunIfLongEnough(List<SignalRecord> timeline, int runStart, int runEnd, SignalLimits limits,
                                           String machineId, String testRunId, SignalType signalId,
                                           List<ReliabilityEvent> events) {
        int length = runEnd - runStart + 1;
        if (length < limits.stuckOutOfRangeConsecutiveCount()) {
            return;
        }
        List<String> triggeringIds = new ArrayList<>(length);
        for (int i = runStart; i <= runEnd; i++) {
            triggeringIds.add(timeline.get(i).messageId());
        }
        events.add(new ReliabilityEvent(ReliabilityRuleType.STUCK_OUT_OF_RANGE, machineId, testRunId, signalId,
                triggeringIds, length + " consecutive samples outside the safe range ["
                + limits.safeMin() + ", " + limits.safeMax() + "]"));
    }

    private boolean isOutOfRange(double value, SignalLimits limits) {
        return value < limits.safeMin() || value > limits.safeMax();
    }

    private String groupKey(String machineId, String testRunId, SignalType signalId) {
        return machineId + "|" + testRunId + "|" + signalId;
    }
}
