package com.manas.telemetryreliability.reliability;

import com.manas.telemetryreliability.generator.SyntheticTelemetryGenerator;
import com.manas.telemetryreliability.model.SignalRecord;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Diffs the real {@link ReliabilityDetector} against the deliberately
 * slower, independently written {@link ReferenceOracleDetector} to prove
 * the fast detector's hash-grouped, single-pass implementation agrees with
 * an obviously-correct one. Run over a modest slice (4 of the 40 main-run
 * signals, including a mix of seeded and clean runs) rather than the full
 * 250,000-record corpus, since the oracle's linear key discovery and
 * insertion sort are O(n^2)-shaped and not meant to run at that scale;
 * see the oracle's javadoc.
 */
class ReferenceOracleDiffTest {

    @Test
    void realDetectorAgreesWithTheSlowReferenceOracleOnAModestSlice() {
        SyntheticTelemetryGenerator generator = new SyntheticTelemetryGenerator();
        SyntheticTelemetryGenerator.GeneratedCorpus corpus = generator.generateMainCorpus(4004L);

        // A slice covering 6 runs (a mix of seeded-event runs and clean runs)
        // rather than the full 40, to keep the O(n^2) oracle's runtime modest.
        List<SignalRecord> slice = new ArrayList<>();
        for (SignalRecord record : corpus.records()) {
            int runIndex = Integer.parseInt(record.testRunId().substring(record.testRunId().length() - 4));
            if (runIndex < 6 || (runIndex >= 24 && runIndex < 27)) {
                slice.add(record);
            }
        }

        ReliabilityDetector detector = new ReliabilityDetector();
        List<ReliabilityEvent> real = new ArrayList<>(detector.detect(slice));
        List<ReliabilityEvent> oracle = new ArrayList<>(ReferenceOracleDetector.detect(slice));

        Comparator<ReliabilityEvent> byKey = Comparator
                .comparing((ReliabilityEvent e) -> e.machineId())
                .thenComparing(ReliabilityEvent::testRunId)
                .thenComparing(e -> e.signalId().name())
                .thenComparing(e -> e.ruleType().name());
        real.sort(byKey);
        oracle.sort(byKey);
        // Triggering message id order is not itself part of the identity being
        // compared here (both implementations build it left to right off the
        // same sorted timeline, so it is already consistent); sort it too for
        // a fully order-independent comparison.
        List<ReliabilityEvent> realNormalized = real.stream()
                .map(e -> new ReliabilityEvent(e.ruleType(), e.machineId(), e.testRunId(), e.signalId(),
                        e.triggeringMessageIds().stream().sorted().toList(), ""))
                .toList();
        List<ReliabilityEvent> oracleNormalized = oracle.stream()
                .map(e -> new ReliabilityEvent(e.ruleType(), e.machineId(), e.testRunId(), e.signalId(),
                        e.triggeringMessageIds().stream().sorted().toList(), ""))
                .toList();

        System.out.println("=== ReferenceOracleDiffTest: " + slice.size() + " records, "
                + real.size() + " real events, " + oracle.size() + " oracle events ===");
        assertThat(realNormalized).isEqualTo(oracleNormalized);
        System.out.println("real detector and reference oracle: exact match, 0 mismatches");
    }
}
