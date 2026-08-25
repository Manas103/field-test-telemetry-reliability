package com.manas.telemetryreliability.engine;

import com.manas.telemetryreliability.model.SignalRecord;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.List;
import java.util.Map;

/**
 * Canonical serialization and SHA-256 digest of a set of per-machine
 * timelines, as produced by {@link TelemetryIngestEngine#sortedTimelines()}.
 * The digest is over the final <em>state</em> (machine id, signal id,
 * timestamp, value; deliberately not messageId, since two different
 * delivery attempts of the same logical sample must fold into the same
 * state) so that a clean, in-order ingest and a duplicated, shuffled replay
 * of the same canonical event set produce byte-identical output whenever
 * they truly agree, and a genuinely different final state (a lost or
 * double-applied record) is guaranteed to produce a different digest.
 */
public final class StateDigestUtil {

    public static String digest(Map<String, List<SignalRecord>> sortedTimelines) {
        StringBuilder canonical = new StringBuilder();
        List<String> machineIds = sortedTimelines.keySet().stream().sorted().toList();
        for (String machineId : machineIds) {
            for (SignalRecord record : sortedTimelines.get(machineId)) {
                canonical.append(record.machineId())
                        .append('|').append(record.testRunId())
                        .append('|').append(record.signalId())
                        .append('|').append(record.timestamp())
                        .append('|').append(record.value())
                        .append('\n');
            }
        }
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] hash = md.digest(canonical.toString().getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(hash.length * 2);
            for (byte b : hash) {
                hex.append(String.format("%02x", b));
            }
            return hex.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 not available", e);
        }
    }

    private StateDigestUtil() {
    }
}
