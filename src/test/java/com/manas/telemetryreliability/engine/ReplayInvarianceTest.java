package com.manas.telemetryreliability.engine;

import com.manas.telemetryreliability.generator.NoisyStreamBuilder;
import com.manas.telemetryreliability.generator.SyntheticTelemetryGenerator;
import com.manas.telemetryreliability.model.SignalRecord;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Claims 1 through 4: "250,000 simulated CAN-bus machine records",
 * "40 prototype test runs", "deduplicated on message id", and
 * "a 5%-duplicated, out-of-order replay produced an identical SHA-256
 * state digest". Generates the full 250,000-record corpus, folds a clean
 * in-order ingest and a duplicated/shuffled replay of the exact same
 * canonical records into two independent {@link TelemetryIngestEngine}
 * instances, and diffs their final-state SHA-256 digests.
 *
 * <p>Raw counts are printed to stdout; {@code mvn -q -o test
 * -Dtest=ReplayInvarianceTest} output is committed at
 * {@code docs/benchmark_output.txt}.
 */
class ReplayInvarianceTest {

    @Test
    void twoHundredFiftyThousandRecordCorpusAcrossFortyRunsReplaysToAnIdenticalDigest() {
        SyntheticTelemetryGenerator generator = new SyntheticTelemetryGenerator();
        SyntheticTelemetryGenerator.GeneratedCorpus corpus = generator.generateMainCorpus(1001L);

        System.out.println("=== ReplayInvarianceTest: main corpus ===");
        System.out.println("total records: " + corpus.records().size());
        System.out.println("machine count: " + corpus.machineCount());
        System.out.println("test run count: " + corpus.testRunCount());
        System.out.println("seeded reliability events: " + corpus.seededEvents().size());

        // 250,000 is the nominal scale (8 machines x 5 runs x 5 signals x
        // 1,250 samples); the arriving corpus is 120 samples smaller because
        // the 8 seeded DROPOUT_GAP events each genuinely remove 15
        // consecutive samples from their signal's timeline (a real dropout
        // means those samples were never sent, not that they were sent and
        // lost in transit after arriving here). 250_000 - 8*15 = 249_880.
        // An earlier version of this test asserted hasSize(250_000) and
        // failed here, before the digest logic ever ran; the fix is this
        // assertion, not the generator, since a corpus with no missing
        // samples could never exercise DROPOUT_GAP at all.
        int expectedDropoutRemovals = 8 * 15;
        int expectedCorpusSize = 250_000 - expectedDropoutRemovals;
        assertThat(corpus.records()).hasSize(expectedCorpusSize);
        assertThat(corpus.testRunCount()).isEqualTo(40);
        assertThat(corpus.machineCount()).isEqualTo(8);
        assertThat(corpus.seededEvents()).hasSize(24);

        // Clean, in-order ingest.
        TelemetryIngestEngine cleanEngine = new TelemetryIngestEngine();
        for (SignalRecord record : corpus.records()) {
            cleanEngine.ingest(record);
        }
        String cleanDigest = StateDigestUtil.digest(cleanEngine.sortedTimelines());

        // Noisy replay: 5% duplicated deliveries, fully shuffled out of order.
        List<SignalRecord> noisy = NoisyStreamBuilder.buildNoisyStream(corpus.records(), 0.05, 2002L);
        int duplicatesInjected = noisy.size() - corpus.records().size();

        TelemetryIngestEngine noisyEngine = new TelemetryIngestEngine();
        for (SignalRecord record : noisy) {
            noisyEngine.ingest(record);
        }
        String noisyDigest = StateDigestUtil.digest(noisyEngine.sortedTimelines());

        System.out.println("noisy stream size (after 5% duplication + shuffle): " + noisy.size());
        System.out.println("duplicates injected: " + duplicatesInjected);
        System.out.println("clean-ingest distinct message ids: " + cleanEngine.distinctMessageIdsSeen());
        System.out.println("noisy-replay distinct message ids: " + noisyEngine.distinctMessageIdsSeen());
        System.out.println("clean final-state digest (SHA-256): " + cleanDigest);
        System.out.println("noisy final-state digest (SHA-256): " + noisyDigest);
        System.out.println("identical final state after noisy replay: " + cleanDigest.equals(noisyDigest));

        assertThat(cleanEngine.distinctMessageIdsSeen()).isEqualTo(expectedCorpusSize);
        assertThat(noisyEngine.distinctMessageIdsSeen()).isEqualTo(expectedCorpusSize);
        assertThat(noisyEngine.totalRecordCount()).isEqualTo(expectedCorpusSize);
        assertThat(duplicatesInjected).isCloseTo((int) Math.round(corpus.records().size() * 0.05), org.assertj.core.data.Offset.offset(1));
        assertThat(noisyDigest).isEqualTo(cleanDigest);
    }
}
