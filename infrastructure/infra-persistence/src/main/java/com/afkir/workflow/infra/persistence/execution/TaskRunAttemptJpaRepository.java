package com.afkir.workflow.infra.persistence.execution;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface TaskRunAttemptJpaRepository
        extends JpaRepository<TaskRunAttemptEntity, TaskRunAttemptEntity.Key> {

    List<TaskRunAttemptEntity> findByTaskRunIdInOrderByNumber(Collection<UUID> taskRunIds);

    @Modifying
    @Query("DELETE FROM TaskRunAttemptEntity a WHERE a.taskRunId = :taskRunId AND a.number > :number")
    void deleteAfter(@Param("taskRunId") UUID taskRunId, @Param("number") int number);
}
