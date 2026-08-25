package com.manas.telemetryreliability.engine;

import com.manas.telemetryreliability.model.SignalRecord;
import com.manas.telemetryreliability.model.SignalType;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** Small, direct unit tests of {@link TelemetryIngestEngine}'s dedup and
 * timeline-building behavior, independent of the 250,000-record scale
 * measured by {@code ReplayInvarianceTest}. */
class TelemetryIngestEngineTest {

    @Test
    void duplicateMessageIdIsIgnoredOnSecondIngest() {
        TelemetryIngestEngine engine = new TelemetryIngestEngine();
        SignalRecord record = new SignalRecord("msg-1", "MACHINE-00", "RUN-0000",
                SignalType.ENGINE_RPM, Instant.parse("2026-06-01T00:00:00Z"), 1200.0);

        assertThat(engine.ingest(record)).isTrue();
        assertThat(engine.ingest(record)).isFalse();
        assertThat(engine.distinctMessageIdsSeen()).isEqualTo(1);
        assertThat(engine.totalRecordCount()).isEqualTo(1);
    }

    @Test
    void recordsFromDifferentMachinesFormSeparateTimelines() {
        TelemetryIngestEngine engine = new TelemetryIngestEngine();
        engine.ingest(new SignalRecord("m1", "MACHINE-00", "RUN-0000", SignalType.ENGINE_RPM, Instant.parse("2026-06-01T00:00:00Z"), 1200.0));
        engine.ingest(new SignalRecord("m2", "MACHINE-01", "RUN-0001", SignalType.ENGINE_RPM, Instant.parse("2026-06-01T00:00:00Z"), 1300.0));

        assertThat(engine.machineCount()).isEqualTo(2);
        assertThat(engine.totalRecordCount()).isEqualTo(2);
    }

    @Test
    void sortedTimelinesAreOrderedByTimestampRegardlessOfIngestOrder() {
        TelemetryIngestEngine engine = new TelemetryIngestEngine();
        Instant t0 = Instant.parse("2026-06-01T00:00:00Z");
        engine.ingest(new SignalRecord("m3", "MACHINE-00", "RUN-0000", SignalType.ENGINE_RPM, t0.plusSeconds(2), 1400.0));
        engine.ingest(new SignalRecord("m1", "MACHINE-00", "RUN-0000", SignalType.ENGINE_RPM, t0, 1200.0));
        engine.ingest(new SignalRecord("m2", "MACHINE-00", "RUN-0000", SignalType.ENGINE_RPM, t0.plusSeconds(1), 1300.0));

        Map<String, List<SignalRecord>> timelines = engine.sortedTimelines();
        List<SignalRecord> timeline = timelines.get("MACHINE-00");
        assertThat(timeline).extracting(SignalRecord::messageId).containsExactly("m1", "m2", "m3");
    }
}
