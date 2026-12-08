package com.afkir.workflow.domain.execution;

import java.util.List;

public interface TaskRunRepository {

    TaskRun save(TaskRun taskRun);

    /**
     * Saves every Task run in one transaction: all of them, or none if one cannot be saved.
     * Returns them as saved, in the given order.
     */
    List<TaskRun> saveAll(List<TaskRun> taskRuns);

    List<TaskRun> findByExecutionIdOrderBySequence(ExecutionId executionId);

}