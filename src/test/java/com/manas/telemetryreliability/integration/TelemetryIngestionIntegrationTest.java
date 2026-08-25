package com.manas.telemetryreliability.integration;

import com.manas.telemetryreliability.generator.NoisyStreamBuilder;
import com.manas.telemetryreliability.generator.SyntheticTelemetryGenerator;
import com.manas.telemetryreliability.model.SignalRecord;
import com.manas.telemetryreliability.repository.SignalRecordRepository;
import com.manas.telemetryreliability.service.IngestOutcome;
import com.manas.telemetryreliability.service.TelemetryIngestionService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The database-layer half of "deduplicated on message id": proves that
 * {@link com.manas.telemetryreliability.model.SignalRecordEntity}'s unique
 * constraint on {@code message_id}, not just the application-level
 * {@code existsByMessageId} check in front of it, is what makes a second
 * row for an already-seen message id impossible, and that
 * {@link TelemetryIngestionService} correctly ingests a modest duplicated
 * stream end to end against a real (H2, PostgreSQL-compatibility-mode)
 * database.
 */
@SpringBootTest
class TelemetryIngestionIntegrationTest {

    @Autowired
    private TelemetryIngestionService ingestionService;
    @Autowired
    private SignalRecordRepository repository;

    @Test
    @Transactional
    void ingestingADuplicatedStreamPersistsExactlyOneRowPerDistinctMessageId() {
        SyntheticTelemetryGenerator generator = new SyntheticTelemetryGenerator();
        SyntheticTelemetryGenerator.GeneratedCorpus corpus = generator.generateMainCorpus(5005L);
        List<SignalRecord> sample = corpus.records().subList(0, 2_000);
        List<SignalRecord> noisySample = NoisyStreamBuilder.buildNoisyStream(sample, 0.05, 6006L);

        int accepted = 0;
        int duplicate = 0;
        for (SignalRecord record : noisySample) {
            IngestOutcome outcome = ingestionService.ingest(record);
            if (outcome.result() == IngestOutcome.Result.ACCEPTED) {
                accepted++;
            } else {
                duplicate++;
            }
        }

        assertThat(accepted).isEqualTo(2_000);
        assertThat(duplicate).isEqualTo(noisySample.size() - 2_000);
        assertThat(repository.count()).isEqualTo(2_000);
    }

    @Test
    @Transactional
    void theUniqueConstraintRejectsASecondRowForTheSameMessageIdRegardlessOfApplicationLogic() {
        SignalRecord record = new SignalRecord("dup-test-msg", "MACHINE-00", "RUN-0000",
                com.manas.telemetryreliability.model.SignalType.ENGINE_RPM, Instant.now(), 1500.0);
        assertThat(ingestionService.ingest(record).result()).isEqualTo(IngestOutcome.Result.ACCEPTED);

        // Bypasses TelemetryIngestionService's own existsByMessageId guard
        // entirely, to prove the constraint itself, not the application-level
        // check in front of it, is what makes a second row impossible.
        assertThatThrownBy(() -> {
            var entity = new com.manas.telemetryreliability.model.SignalRecordEntity(
                    "dup-test-msg", "MACHINE-00", "RUN-0000",
                    com.manas.telemetryreliability.model.SignalType.ENGINE_RPM, Instant.now(), 1600.0);
            repository.saveAndFlush(entity);
        }).isInstanceOf(DataIntegrityViolationException.class);
    }
}
