package com.manas.telemetryreliability.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

import java.time.Instant;

/**
 * The persisted form of a {@link SignalRecord}. The unique constraint on
 * {@code message_id} is the real, database-enforced half of "deduplicated
 * on message id": even if the application-level check in
 * {@link com.manas.telemetryreliability.service.TelemetryIngestionService}
 * were ever wrong, a second row for an already-seen message id cannot
 * exist at the database layer.
 */
@Entity
@Table(name = "signal_record",
        uniqueConstraints = @UniqueConstraint(name = "uq_signal_record_message_id", columnNames = "message_id"),
        indexes = @Index(name = "ix_signal_record_machine_run_signal_ts",
                columnList = "machine_id,test_run_id,signal_id,recorded_at"))
public class SignalRecordEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "message_id", nullable = false, length = 64)
    private String messageId;

    @Column(name = "machine_id", nullable = false, length = 32)
    private String machineId;

    @Column(name = "test_run_id", nullable = false, length = 32)
    private String testRunId;

    @Enumerated(EnumType.STRING)
    @Column(name = "signal_id", nullable = false, length = 32)
    private SignalType signalId;

    @Column(name = "recorded_at", nullable = false)
    private Instant timestamp;

    // Named signal_value, not value: H2 in PostgreSQL-compatibility mode
    // treats VALUE as a reserved word, and "create table ... (value ...)"
    // fails DDL generation with a syntax error at startup, which is why
    // TelemetryIngestionIntegrationTest originally failed with "Table
    // SIGNAL_RECORD not found" (the table was never created at all; the
    // real DDL error was logged, not surfaced by that test's own
    // exception). PostgreSQL itself is more permissive here, but the column
    // name should not depend on which dialect happens to tolerate it.
    @Column(name = "signal_value", nullable = false)
    private double value;

    protected SignalRecordEntity() {
        // JPA
    }

    public SignalRecordEntity(String messageId, String machineId, String testRunId, SignalType signalId,
                               Instant timestamp, double value) {
        this.messageId = messageId;
        this.machineId = machineId;
        this.testRunId = testRunId;
        this.signalId = signalId;
        this.timestamp = timestamp;
        this.value = value;
    }

    public Long getId() {
        return id;
    }

    public String getMessageId() {
        return messageId;
    }

    public String getMachineId() {
        return machineId;
    }

    public String getTestRunId() {
        return testRunId;
    }

    public SignalType getSignalId() {
        return signalId;
    }

    public Instant getTimestamp() {
        return timestamp;
    }

    public double getValue() {
        return value;
    }
}
