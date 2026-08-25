package com.manas.telemetryreliability.service;

import com.manas.telemetryreliability.model.SignalRecord;
import com.manas.telemetryreliability.model.SignalRecordEntity;
import com.manas.telemetryreliability.repository.SignalRecordRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The database-backed ingest path. Deduplication has two layers here on
 * purpose: an {@code existsByMessageId} check saves a doomed insert in the
 * common case, and {@code SignalRecordEntity}'s unique constraint on
 * {@code message_id} is the real guarantee that survives even if the
 * application-level check above it raced and lost (exactly the shape used
 * by this portfolio's other exactly-once ingestion services; see
 * {@code card-authorization-gateway} and
 * {@code caregiver-alert-triage-escalation}).
 *
 * <p>The in-memory {@link com.manas.telemetryreliability.engine.TelemetryIngestEngine}
 * used for the 250,000-record replay-invariance measurement has no JPA
 * dependency and is not wired through this service; it is unit-testable
 * and fast without a database, matching this portfolio's precedent of
 * keeping the measured engine pure and the persistence path a thin adapter
 * around it.
 */
@Service
public class TelemetryIngestionService {

    private static final Logger log = LoggerFactory.getLogger(TelemetryIngestionService.class);

    private final SignalRecordRepository repository;

    public TelemetryIngestionService(SignalRecordRepository repository) {
        this.repository = repository;
    }

    @Transactional
    public IngestOutcome ingest(SignalRecord record) {
        if (repository.existsByMessageId(record.messageId())) {
            return IngestOutcome.duplicate(record.machineId(), record.messageId());
        }
        try {
            repository.save(new SignalRecordEntity(record.messageId(), record.machineId(), record.testRunId(),
                    record.signalId(), record.timestamp(), record.value()));
            return IngestOutcome.accepted(record.machineId(), record.messageId());
        } catch (DataIntegrityViolationException e) {
            // Lost a race against a concurrent insert of the same message id;
            // the unique constraint, not this catch block, is the guarantee.
            log.debug("duplicate message id rejected at the constraint: {}", record.messageId());
            return IngestOutcome.duplicate(record.machineId(), record.messageId());
        }
    }
}
