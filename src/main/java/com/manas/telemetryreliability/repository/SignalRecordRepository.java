package com.manas.telemetryreliability.repository;

import com.manas.telemetryreliability.model.SignalRecordEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface SignalRecordRepository extends JpaRepository<SignalRecordEntity, Long> {

    boolean existsByMessageId(String messageId);

    List<SignalRecordEntity> findByMachineIdOrderByTimestampAsc(String machineId);

    long countByTestRunId(String testRunId);
}
