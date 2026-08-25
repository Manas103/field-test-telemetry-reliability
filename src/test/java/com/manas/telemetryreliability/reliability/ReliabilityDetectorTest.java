package com.manas.telemetryreliability.reliability;

import com.manas.telemetryreliability.generator.SyntheticTelemetryGenerator;
import com.manas.telemetryreliability.model.SignalRecord;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Claims 5 and 6: "flagged 24 of 24 seeded reliability events naming the
 * exact triggering signal rows" and "0 false positives across 40 healthy
 * runs". Runs the real {@link ReliabilityDetector} against the main
 * 250,000-record corpus (24 seeded events across a 24-run subset of its 40
 * test runs) and separately against a second, additional corpus of 40
 * healthy runs carrying no seeded events at all (see
 * {@link SyntheticTelemetryGenerator}'s class javadoc for why that second
 * corpus is not counted toward the 250,000/40-run figures).
 *
 * <p>Raw counts are printed to stdout; {@code mvn -q -o test
 * -Dtest=ReliabilityDetectorTest} output is committed at
 * {@code docs/benchmark_output.txt}.
 */
class ReliabilityDetectorTest {

    @Test
    void allTwentyFourSeededEventsAreFlaggedNamingTheExactTriggeringRows() {
        SyntheticTelemetryGenerator generator = new SyntheticTelemetryGenerator();
        SyntheticTelemetryGenerator.GeneratedCorpus corpus = generator.generateMainCorpus(1001L);
        assertThat(corpus.seededEvents()).hasSize(24);

        ReliabilityDetector detector = new ReliabilityDetector();
        List<ReliabilityEvent> flagged = detector.detect(corpus.records());

        System.out.println("=== ReliabilityDetectorTest: seeded-event detection ===");
        System.out.println("seeded events: " + corpus.seededEvents().size());
        System.out.println("flagged events: " + flagged.size());

        // Index flagged events by (machineId, testRunId, signalId, ruleType); the
        // generator places at most one seeded event per (run, signal) pair, so
        // this key is unique per seeded event.
        int matchedCount = 0;
        for (SyntheticTelemetryGenerator.SeededEvent seeded : corpus.seededEvents()) {
            ReliabilityEvent match = findMatching(flagged, seeded);
            System.out.println(seeded.ruleType() + " " + seeded.testRunId() + " " + seeded.signalId()
                    + " -> " + (match != null ? "FOUND, rows=" + match.triggeringMessageIds() : "MISSING"));
            assertThat(match).as("seeded event %s on %s/%s", seeded.ruleType(), seeded.testRunId(), seeded.signalId()).isNotNull();

            // The exact triggering rows the detector cites must be exactly the
            // rows the generator actually seeded, not merely an overlapping set.
            Set<String> expected = new HashSet<>(seeded.triggeringMessageIds());
            Set<String> actual = new HashSet<>(match.triggeringMessageIds());
            assertThat(actual).as("triggering rows for %s on %s/%s", seeded.ruleType(), seeded.testRunId(), seeded.signalId())
                    .isEqualTo(expected);
            matchedCount++;
        }

        assertThat(matchedCount).isEqualTo(24);
        System.out.println("seeded events matched with exact triggering rows: " + matchedCount + " / 24");
    }

    @Test
    void zeroFalsePositivesAcrossFortyHealthyRuns() {
        SyntheticTelemetryGenerator generator = new SyntheticTelemetryGenerator();
        List<SignalRecord> healthyRecords = generator.generateHealthyRuns(40, 3003L);

        ReliabilityDetector detector = new ReliabilityDetector();
        List<ReliabilityEvent> flagged = detector.detect(healthyRecords);

        System.out.println("=== ReliabilityDetectorTest: 40 healthy runs ===");
        System.out.println("healthy run records: " + healthyRecords.size());
        System.out.println("false positives: " + flagged.size());
        for (ReliabilityEvent event : flagged) {
            System.out.println("  UNEXPECTED: " + event);
        }

        assertThat(flagged).isEmpty();
    }

    private ReliabilityEvent findMatching(List<ReliabilityEvent> flagged, SyntheticTelemetryGenerator.SeededEvent seeded) {
        List<ReliabilityEvent> candidates = new ArrayList<>();
        for (ReliabilityEvent event : flagged) {
            if (event.ruleType() == seeded.ruleType()
                    && event.machineId().equals(seeded.machineId())
                    && event.testRunId().equals(seeded.testRunId())
                    && event.signalId() == seeded.signalId()) {
                candidates.add(event);
            }
        }
        return candidates.isEmpty() ? null : candidates.get(0);
    }
}
