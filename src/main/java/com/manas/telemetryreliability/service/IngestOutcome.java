package com.manas.telemetryreliability.service;

public record IngestOutcome(Result result, String machineId, String messageId) {

    public enum Result {
        ACCEPTED,
        DUPLICATE
    }

    public static IngestOutcome accepted(String machineId, String messageId) {
        return new IngestOutcome(Result.ACCEPTED, machineId, messageId);
    }

    public static IngestOutcome duplicate(String machineId, String messageId) {
        return new IngestOutcome(Result.DUPLICATE, machineId, messageId);
    }
}
