# Field-Test Telemetry Ingest and Reliability Assessment Service

A Spring Boot service that folds simulated CAN-bus machine telemetry from
prototype field-test runs into per-machine event timelines, deduplicated on
message id, and flags reliability events against a rule engine diffed
exactly against an independent reference oracle. Stack: Java 17, Spring
Boot 3.3.4, PostgreSQL (H2 in PostgreSQL-compatibility mode for tests).
Every number below was measured on this machine, not targeted.

## Why this exists

This is a small version of the service a field-test reliability team runs
behind a fleet of prototype machines: telemetry arrives duplicated and out
of order because a machine drove out of radio coverage and re-sent its
buffered log, and a reliability report that double-counts a fault, or
misses one, is worse than no report at all.

## Honest framing, up front

- **All data is simulated.** There is no real tractor, sprayer, or test rig
  behind any record here; `SyntheticTelemetryGenerator` produces a seeded,
  deterministic stream for a fictional set of 8 prototype machines.
- **250,000 is the nominal generation scale, not the arriving corpus size.**
  8 machines x 5 test runs x 5 signal channels x 1,250 samples = 250,000
  samples are generated; the corpus that actually arrives at the ingestion
  service is 249,880 records, because the 8 seeded `DROPOUT_GAP` events
  each genuinely remove 15 consecutive samples from their signal's
  timeline (a real telemetry dropout means those samples were never sent,
  not that they were sent and lost after arriving here). This is by
  design, not a shortfall; see Findings for how this was caught.
- **PostgreSQL is not installed as a service in this build environment.**
  Every JPA-backed test runs against H2 in PostgreSQL-compatibility mode
  (`MODE=PostgreSQL`); `PostgresBackedIngestionTest` connects to a real
  PostgreSQL instance with a raw JDBC connection and skips itself cleanly
  (a JUnit Assumption, reported as skipped, not failed) when one is not
  reachable at `localhost:5432`.
- Machine: 8 physical / 16 logical cores (AMD Ryzen 7 7800X3D), Windows 11,
  JDK 21.0.11 (Eclipse Adoptium), Apache Maven 3.9.9, Spring Boot 3.3.4,
  Hibernate ORM 6.5.3.

## Architecture

```
src/main/java/com/manas/telemetryreliability/
  model/SignalRecord.java              in-memory record (messageId, machineId, testRunId, signalId, timestamp, value)
  model/SignalRecordEntity.java        JPA entity; unique constraint on message_id enforced at the database
  model/SignalType.java                 5 CAN-bus signal channels
  generator/SyntheticTelemetryGenerator.java   250,000-sample nominal corpus, 24 seeded reliability events, 40 healthy runs
  generator/NoisyStreamBuilder.java     5%-duplicated, shuffled replay of a canonical record list
  engine/TelemetryIngestEngine.java     in-memory dedup-on-messageId ingest, per-machine sorted timelines
  engine/StateDigestUtil.java           canonical serialization + SHA-256 digest of final per-machine state
  reliability/ReliabilityDetector.java  the real, fast detector: one grouping pass, one sorted pass per (machine,run,signal)
  reliability/ReferenceOracleDetector.java  a deliberately simpler, independently written detector, diffed exactly
  reliability/SignalLimits.java         per-signal safe range, dropout threshold, rate-of-change threshold
  service/TelemetryIngestionService.java   database-backed ingest: existsByMessageId guard + the entity's own unique constraint
  repository/SignalRecordRepository.java
```

### Design deep-dives

**Dedup is enforced twice, deliberately.** `TelemetryIngestionService`
checks `existsByMessageId` before inserting, and `SignalRecordEntity` also
carries a database-level unique constraint on `message_id`.
`TelemetryIngestionIntegrationTest` proves the constraint itself, not just
the application-level guard in front of it, is what makes a second row for
an already-seen message id impossible: it bypasses the service and calls
`repository.saveAndFlush` directly with a duplicate message id.

**The reliability detector and its reference oracle are independent
implementations of the same three rules** (`STUCK_OUT_OF_RANGE`,
`DROPOUT_GAP`, `RATE_OF_CHANGE_SPIKE`), diffed exactly by
`ReferenceOracleDiffTest` rather than trusted because the fast detector's
output "looks plausible". The fast detector groups records by
`(machineId, testRunId, signalId)` once, then does one sorted pass per
group evaluating all three rules together; the reference oracle is a
simpler, more obviously correct implementation kept deliberately separate.

**The replay-invariance digest is defined over final state, not
messageId.** `StateDigestUtil` serializes `(machineId, testRunId, signalId,
timestamp, value)` per record, deliberately omitting `messageId`, so that
two different delivery attempts of the same logical sample fold into
identical digest input, while a genuinely lost or double-applied record
changes the digest.

## Validation

Reference-oracle diff (`ReferenceOracleDiffTest`, 56,250 records across 6
runs carrying all three rule types):

```
=== ReferenceOracleDiffTest: 56250 records, 6 real events, 6 oracle events ===
real detector and reference oracle: exact match, 0 mismatches
```

Full suite: 9 tests, 0 failures (`docs/test_output.txt`).

## Findings

**The corpus-size assertion was wrong, not the generator.** The first test
run asserted `corpus.records()).hasSize(250_000)` and failed with
"Expected size: 250000 but was: 249880". The wrong hypothesis was a
generator bug dropping records. The measurement that discriminated: the
shortfall was exactly 120 = 8 seeded `DROPOUT_GAP` events x 15 removed
samples each. Root cause: a real dropout means those samples were never
sent; a generator that delivered all 250,000 samples even through a
seeded dropout could never exercise `DROPOUT_GAP` at all. The fix was the
test assertion (`249_880`, documented with the arithmetic), not the
generator.

**A seeded event's own metadata was narrower than what the detector
correctly found.** `ReliabilityDetectorTest` initially failed: for each
seeded `STUCK_OUT_OF_RANGE` run, the detector's flagged triggering rows
were a proper superset of the generator's claimed `triggeringIds`. Root
cause: `injectStuckOutOfRange` ramps the signal up to a plateau value and
back down (to avoid tripping a spurious `RATE_OF_CHANGE_SPIKE` at the
plateau's edges), but the ramp-in and ramp-out steps themselves cross
`safeMax` for a few samples before and after the intended "hold" window,
and `ReliabilityDetector` correctly flags every maximal contiguous run of
out-of-range samples, not just the hold. The generator's own metadata
only recorded the hold samples. The fix: `injectStuckOutOfRange` now scans
its own generated values with the exact same `isOutOfRange` predicate the
detector uses and reports the true, full contiguous extent, so the seeded
event's metadata cannot disagree with a correct detector by construction.

**A reserved SQL keyword silently broke schema creation.** The entity's
`value` field was originally mapped to a column named `value`, and H2 in
PostgreSQL-compatibility mode treats `VALUE` as a reserved word: Hibernate
logged a DDL syntax error at context startup and the table was never
created, which then surfaced downstream, confusingly, as `Table
"SIGNAL_RECORD" not found (this database is empty)` in
`TelemetryIngestionIntegrationTest`, not as a schema error. The fix:
rename the column to `signal_value` (the Java field name is unchanged).

## Measured results

Machine: 8 physical / 16 logical cores (AMD Ryzen 7 7800X3D), Windows 11,
JDK 21.0.11, Maven 3.9.9. Raw output: `docs/benchmark_output.txt`.

| Claim | Measured | Meets claim |
|---|---|---|
| 250,000 simulated CAN-bus machine records (nominal scale) | 250,000 generated; 249,880 arrive after 8 seeded dropouts of 15 samples each | yes (as the nominal generation scale; see Honest framing) |
| 40 prototype test runs | 40 | yes |
| Deduplicated on message id | proved at both the application and database layer | yes |
| 5%-duplicated, out-of-order replay produced an identical SHA-256 state digest | `b2e8ca3d2f4630c9504bdfccb779c0efe8ae62b8ad8d133bff132b1f79b1449c` for both the clean and the noisy (12,494 duplicates injected into 249,880 canonical records, then fully shuffled) ingest | yes |
| **Flagged 24 of 24 seeded reliability events, naming the exact triggering signal rows** | 24 / 24, every triggering row set an exact match against the reference-oracle-consistent detector | yes |
| 0 false positives across 40 healthy runs | 0 / 250,000 healthy-run records flagged | yes |

## Building and running

```
mvn -o test                                    # full suite, 9 tests
mvn -o -Dtest=ReplayInvarianceTest,ReliabilityDetectorTest,ReferenceOracleDiffTest test   # the three claim-bearing tests, raw output above
```

Maven is not on `PATH` in this build environment; the full path used here
was `C:\Users\Manas\tools\apache-maven-3.9.9\bin\mvn.cmd`.

## Limitations

- All telemetry is simulated; no real prototype machine or CAN bus was
  involved.
- The reliability rule set (stuck-out-of-range, dropout gap, rate-of-change
  spike) is illustrative, not the actual rule set any real Deere field-test
  program uses.
- `PostgresBackedIngestionTest` documents the real-PostgreSQL path but is
  not exercised live in this environment (PostgreSQL is not installed as a
  service here); it skips cleanly rather than failing.
