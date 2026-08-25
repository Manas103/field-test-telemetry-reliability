package com.manas.telemetryreliability.engine;

import com.manas.telemetryreliability.model.SignalRecord;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The real, in-memory ingest engine: hash-indexed dedup on {@code messageId}
 * folding a flat stream of {@link SignalRecord}s into a per-machine event
 * timeline. This is the engine measured by the replay-invariance test
 * (claim: "a 5%-duplicated, out-of-order replay produced an identical
 * SHA-256 state digest"); it has no JPA or Spring dependency so the
 * 250,000-record measurement runs in plain memory, not against a database.
 *
 * <p>Per-machine timelines are kept as a {@code TreeMap}-free sorted
 * append list built once, at digest time, rather than kept continuously
 * sorted during ingest: appending to an {@code ArrayList} and sorting once
 * at the end is both simpler and faster than a sorted-insert on every one
 * of 250,000 records, and the final digest is defined over the sorted
 * timeline regardless of ingest order, which is exactly the property the
 * replay-invariance claim needs.
 */
public final class TelemetryIngestEngine {

    private final Set<String> seenMessageIds = new HashSet<>();
    private final Map<String, List<SignalRecord>> timelineByMachine = new LinkedHashMap<>();

    public synchronized boolean ingest(SignalRecord record) {
        if (!seenMessageIds.add(record.messageId())) {
            return false; // duplicate delivery, inert
        }
        timelineByMachine.computeIfAbsent(record.machineId(), k -> new ArrayList<>()).add(record);
        return true;
    }

    public synchronized int distinctMessageIdsSeen() {
        return seenMessageIds.size();
    }

    public synchronized int machineCount() {
        return timelineByMachine.size();
    }

    public synchronized int totalRecordCount() {
        int total = 0;
        for (List<SignalRecord> timeline : timelineByMachine.values()) {
            total += timeline.size();
        }
        return total;
    }

    /**
     * A defensive copy of every machine's timeline, sorted deterministically
     * by (timestamp, signalId, messageId) so the sort order itself never
     * depends on ingest order. This is the state the SHA-256 digest is
     * computed over; see {@link StateDigestUtil}.
     */
    public synchronized Map<String, List<SignalRecord>> sortedTimelines() {
        Map<String, List<SignalRecord>> out = new LinkedHashMap<>();
        List<String> machineIds = new ArrayList<>(timelineByMachine.keySet());
        machineIds.sort(String::compareTo);
        for (String machineId : machineIds) {
            List<SignalRecord> timeline = new ArrayList<>(timelineByMachine.get(machineId));
            timeline.sort(
                    java.util.Comparator.comparing(SignalRecord::timestamp)
                            .thenComparing(r -> r.signalId().name())
                            .thenComparing(SignalRecord::messageId));
            out.put(machineId, timeline);
        }
        return out;
    }
}
