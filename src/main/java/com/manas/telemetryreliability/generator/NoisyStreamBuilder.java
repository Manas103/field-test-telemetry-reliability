package com.manas.telemetryreliability.generator;

import com.manas.telemetryreliability.model.SignalRecord;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/**
 * Turns a canonical, in-order record list into a noisy one: a configurable
 * fraction of records are redelivered (the exact same record, same
 * messageId, simulating a machine that drove out of radio coverage and
 * re-sent its buffered log, not a distinct new sample), and the whole
 * combined list is shuffled, reordering records both across machines and
 * within a single machine's own signal timelines.
 */
public final class NoisyStreamBuilder {

    public static List<SignalRecord> buildNoisyStream(List<SignalRecord> canonical, double duplicateFraction, long seed) {
        Random random = new Random(seed);
        List<SignalRecord> noisy = new ArrayList<>(canonical);
        int duplicateCount = (int) Math.round(canonical.size() * duplicateFraction);
        for (int i = 0; i < duplicateCount; i++) {
            noisy.add(canonical.get(random.nextInt(canonical.size())));
        }
        Collections.shuffle(noisy, random);
        return noisy;
    }

    private NoisyStreamBuilder() {
    }
}
