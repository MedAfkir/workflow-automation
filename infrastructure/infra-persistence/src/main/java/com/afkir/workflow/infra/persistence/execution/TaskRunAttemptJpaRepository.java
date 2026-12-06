package com.afkir.workflow.infra.persistence.execution;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface TaskRunAttemptJpaRepository
        extends JpaRepository<TaskRunAttemptEntity, TaskRunAttemptEntity.Key> {

    List<TaskRunAttemptEntity> findByTaskRunIdInOrderByNumber(Collection<UUID> taskRunIds);
}
