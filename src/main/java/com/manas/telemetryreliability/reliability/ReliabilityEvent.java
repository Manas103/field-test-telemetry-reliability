package com.manas.telemetryreliability.reliability;

import com.manas.telemetryreliability.model.SignalType;

import java.util.List;

/**
 * One flagged reliability event. {@code triggeringMessageIds} names the
 * exact signal rows that caused the flag (not just a count), matching the
 * resume bullet's "naming the exact triggering signal rows" claim; every
 * test that checks detection asserts against this field, not just the
 * event count.
 */
public record ReliabilityEvent(
        ReliabilityRuleType ruleType,
        String machineId,
        String testRunId,
        SignalType signalId,
        List<String> triggeringMessageIds,
        String description
) {
}
