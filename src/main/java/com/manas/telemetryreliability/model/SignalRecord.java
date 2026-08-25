package com.manas.telemetryreliability.model;

import java.time.Instant;

/**
 * One CAN-bus signal sample as it comes off a prototype machine's telemetry
 * logger. {@code messageId} is the idempotency key: a machine that drives
 * out of radio coverage and re-sends its buffered log carries the same
 * {@code messageId} on the redelivered records, and double-counting a
 * signal sample (in particular a fault-adjacent one) would corrupt a
 * reliability report exactly the way a double-counted trade would corrupt
 * a P&amp;L. Two {@code SignalRecord} instances with the same
 * {@code messageId} are the same delivery attempt, not two different
 * samples, no matter how many times the transport redelivers it.
 *
 * @param messageId  unique per logical sample; redelivery reuses it
 * @param machineId  the prototype test machine this sample came from
 * @param testRunId  the test run (a bounded logging session) this sample
 *                   belongs to; one machine contributes to several runs
 * @param signalId   which CAN-bus channel this sample is on
 * @param timestamp  logical sample time (not delivery/ingest time)
 * @param value      the decoded engineering-unit value for this channel
 */
public record SignalRecord(
        String messageId,
        String machineId,
        String testRunId,
        SignalType signalId,
        Instant timestamp,
        double value
) {
}
