package com.afkir.workflow.infra.persistence.execution;

import com.afkir.workflow.domain.execution.Attempt;
import com.afkir.workflow.domain.execution.AttemptState;
import com.afkir.workflow.domain.execution.ChildTask;
import com.afkir.workflow.domain.execution.ExecutionId;
import com.afkir.workflow.domain.execution.TaskRun;
import com.afkir.workflow.domain.execution.TaskRunRepository;
import com.afkir.workflow.domain.execution.TaskRunState;
import com.afkir.workflow.domain.task.TaskDefinition;
import com.afkir.workflow.domain.task.TaskId;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

@Component
public class TaskRunRepositoryAdapter implements TaskRunRepository {

    private final TaskRunJpaRepository jpa;
    private final TaskRunAttemptJpaRepository attemptJpa;
    private final ObjectMapper mapper;

    public TaskRunRepositoryAdapter(TaskRunJpaRepository jpa,
                                    TaskRunAttemptJpaRepository attemptJpa,
                                    ObjectMapper mapper) {
        this.jpa = jpa;
        this.attemptJpa = attemptJpa;
        this.mapper = mapper;
    }

    @Override
    @Transactional
    public TaskRun save(TaskRun taskRun) {
        var entity = jpa.findById(taskRun.id())
                .orElseGet(TaskRunEntity::new);

        entity.setId(taskRun.id());
        entity.setExecutionId(taskRun.executionId().value());
        entity.setTaskId(taskRun.taskId().value());
        entity.setTaskType(taskRun.taskType());
        entity.setParentTaskRunId(taskRun.parentTaskRunId());
        entity.setIteration(taskRun.iteration());
        entity.setChildTask(toJson(taskRun.childTask()));
        entity.setIterationConcurrency(taskRun.iterationConcurrency());
        entity.setSequence(taskRun.sequence());
        entity.setState(taskRun.state().name());
        entity.setInputs(mapper.valueToTree(taskRun.inputs()));
        entity.setOutputs(mapper.valueToTree(taskRun.outputs()));
        entity.setErrorMessage(taskRun.errorMessage());
        entity.setErrorCode(taskRun.errorCode());
        entity.setStartedAt(taskRun.startedAt());
        entity.setEndedAt(taskRun.endedAt());
        if (entity.getCreatedAt() == null) entity.setCreatedAt(taskRun.createdAt());

        var saved = jpa.save(entity);
        var attempts = taskRun.attempts().stream()
                .map(attempt -> attemptJpa.save(toEntity(taskRun.id(), attempt)))
                .toList();
        // A cancelled Task run no longer holds the Attempt it had planned.
        attemptJpa.deleteAfter(taskRun.id(), taskRun.latestAttemptNumber());
        return toDomain(saved, attempts);
    }

    @Override
    @Transactional
    public List<TaskRun> saveAll(List<TaskRun> taskRuns) {
        return taskRuns.stream().map(this::save).toList();
    }

    @Override
    @Transactional(readOnly = true)
    public List<TaskRun> findByExecutionIdOrderBySequence(ExecutionId executionId) {
        var entities = jpa.findByExecutionIdOrderBySequence(executionId.value());
        if (entities.isEmpty()) return List.of();
        var attempts = attemptJpa.findByTaskRunIdInOrderByNumber(
                        entities.stream().map(TaskRunEntity::getId).toList())
                .stream()
                .collect(Collectors.groupingBy(TaskRunAttemptEntity::getTaskRunId));
        return entities.stream()
                .map(e -> toDomain(e, attempts.getOrDefault(e.getId(), List.of())))
                .toList();
    }

    // A Child task's definition only has an id, a type and a config: it declares no retry,
    // timeout, dependencies or allowFailure.
    private JsonNode toJson(ChildTask childTask) {
        if (childTask == null) return null;
        var json = new LinkedHashMap<String, Object>();
        json.put("id", childTask.task().id().value());
        json.put("type", childTask.task().type());
        json.put("config", childTask.task().config());
        json.put("context", childTask.context());
        return mapper.valueToTree(json);
    }

    private ChildTask toChildTask(JsonNode json) {
        if (json == null || json.isNull()) return null;
        var task = TaskDefinition.of(new TaskId(json.get("id").asString()), json.get("type").asString(),
                jsonToMap(json.get("config")), null, null);
        return new ChildTask(task, jsonToMap(json.get("context")));
    }

    private TaskRunAttemptEntity toEntity(UUID taskRunId, Attempt attempt) {
        var entity = new TaskRunAttemptEntity(taskRunId, attempt.number());
        entity.setState(attempt.state().name());
        entity.setInputs(mapper.valueToTree(attempt.inputs()));
        entity.setOutputs(mapper.valueToTree(attempt.outputs()));
        entity.setErrorMessage(attempt.errorMessage());
        entity.setErrorCode(attempt.errorCode());
        entity.setEarliestStartAt(attempt.earliestStartAt());
        entity.setStartedAt(attempt.startedAt());
        entity.setEndedAt(attempt.endedAt());
        return entity;
    }

    private TaskRun toDomain(TaskRunEntity e, List<TaskRunAttemptEntity> attempts) {
        return new TaskRun(
                e.getId(),
                new ExecutionId(e.getExecutionId()),
                new TaskId(e.getTaskId()),
                e.getTaskType(),
                e.getParentTaskRunId(),
                e.getIteration(),
                toChildTask(e.getChildTask()),
                e.getIterationConcurrency(),
                e.getSequence(),
                TaskRunState.valueOf(e.getState()),
                jsonToMap(e.getInputs()),
                jsonToMap(e.getOutputs()),
                e.getErrorMessage(),
                e.getErrorCode(),
                e.getStartedAt(),
                e.getEndedAt(),
                e.getCreatedAt(),
                attempts.stream().map(this::toDomain).toList()
        );
    }

    private Attempt toDomain(TaskRunAttemptEntity e) {
        return new Attempt(
                e.getNumber(),
                AttemptState.valueOf(e.getState()),
                jsonToMap(e.getInputs()),
                jsonToMap(e.getOutputs()),
                e.getErrorMessage(),
                e.getErrorCode(),
                e.getEarliestStartAt(),
                e.getStartedAt(),
                e.getEndedAt()
        );
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> jsonToMap(JsonNode node) {
        if (node == null || node.isNull()) return Map.of();
        return mapper.convertValue(node, Map.class);
    }
}
