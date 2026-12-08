package com.afkir.workflow.infra.persistence.execution;

import com.afkir.workflow.domain.execution.Execution;
import com.afkir.workflow.domain.execution.ExecutionId;
import com.afkir.workflow.domain.execution.ExecutionRepository;
import com.afkir.workflow.domain.execution.ExecutionSearch;
import com.afkir.workflow.domain.execution.ExecutionState;
import com.afkir.workflow.domain.execution.FailureCause;
import com.afkir.workflow.domain.task.TaskId;
import com.afkir.workflow.domain.workflow.WorkflowId;
import jakarta.persistence.EntityManager;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Component
public class ExecutionRepositoryAdapter implements ExecutionRepository {

    private final ExecutionJpaRepository jpa;
    private final ObjectMapper mapper;
    private final EntityManager em;

    public ExecutionRepositoryAdapter(ExecutionJpaRepository jpa, ObjectMapper mapper, EntityManager em) {
        this.jpa = jpa;
        this.mapper = mapper;
        this.em = em;
    }

    @Override
    @Transactional
    public Execution save(Execution exec) {
        var entity = jpa.findById(exec.id().value())
                .orElseGet(ExecutionEntity::new);

        entity.setId(exec.id().value());
        entity.setWorkflowId(exec.workflowId().value());
        entity.setWorkflowRevisionId(exec.workflowRevisionId());
        entity.setState(exec.state().name());
        entity.setTriggerType(exec.triggerType());
        entity.setTriggerId(exec.triggerId());
        entity.setInputs(mapper.valueToTree(exec.inputs()));
        entity.setOutputs(mapper.valueToTree(exec.outputs()));
        entity.setErrorMessage(exec.errorMessage());
        entity.setStartedAt(exec.startedAt());
        entity.setEndedAt(exec.endedAt());
        if (entity.getCreatedAt() == null) entity.setCreatedAt(exec.createdAt());
        entity.setWaitUntil(exec.waitUntil());
        var cause = exec.failureCause();
        entity.setFailureTaskId(cause == null ? null : cause.taskId().value());
        entity.setFailureAttempt(cause == null ? null : cause.attempt());
        entity.setFailureMaxAttempts(cause == null ? null : cause.maxAttempts());
        
        var saved = jpa.save(entity);
        return toDomain(saved);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<Execution> findById(ExecutionId id) {
        return jpa.findById(id.value()).map(this::toDomain);
    }

    @Override
    @Transactional(readOnly = true)
    public List<Execution> findByWorkflowId(WorkflowId id) {
        return jpa.findByWorkflowIdOrderByCreatedAtDesc(id.value())
                .stream().map(this::toDomain).toList();
    }

    @Override
    @Transactional(readOnly = true)
    public List<Execution> search(ExecutionSearch search) {
        var conditions = new ArrayList<String>();
        var parameters = new HashMap<String, Object>();
        if (!search.states().isEmpty()) {
            conditions.add("e.state IN (:states)");
            parameters.put("states", search.states().stream().map(Enum::name).toList());
        }
        if (isSet(search.workflowKey())) {
            conditions.add("w.\"key\" ILIKE :workflowKey");
            parameters.put("workflowKey", containing(search.workflowKey()));
        }
        if (isSet(search.namespace())) {
            conditions.add("w.namespace ILIKE :namespace");
            parameters.put("namespace", containing(search.namespace()));
        }
        if (isSet(search.triggerType())) {
            conditions.add("UPPER(e.trigger_type) = UPPER(:triggerType)");
            parameters.put("triggerType", search.triggerType());
        }
        if (isSet(search.executionId())) {
            conditions.add("CAST(e.id AS TEXT) ILIKE :executionId");
            parameters.put("executionId", containing(search.executionId()));
        }
        if (isSet(search.text())) {
            conditions.add("(w.\"key\" ILIKE :text OR w.namespace ILIKE :text OR CAST(e.id AS TEXT) ILIKE :text)");
            parameters.put("text", containing(search.text()));
        }

        var sql = "SELECT e.* FROM execution e JOIN workflow w ON w.id = e.workflow_id"
                + (conditions.isEmpty() ? "" : " WHERE " + String.join(" AND ", conditions))
                + " ORDER BY e.created_at DESC LIMIT :limit";
        var query = em.createNativeQuery(sql, ExecutionEntity.class);
        parameters.forEach(query::setParameter);
        query.setParameter("limit", search.limit());

        @SuppressWarnings("unchecked")
        List<ExecutionEntity> entities = query.getResultList();
        return entities.stream().map(this::toDomain).toList();
    }

    private static boolean isSet(String criterion) {
        return criterion != null && !criterion.isBlank();
    }

    // Backslash is Postgres' default LIKE escape character.
    private static String containing(String fragment) {
        var literal = fragment.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
        return "%" + literal + "%";
    }

    private Execution toDomain(ExecutionEntity e) {
        return new Execution(
                new ExecutionId(e.getId()),
                new WorkflowId(e.getWorkflowId()),
                e.getWorkflowRevisionId(),
                ExecutionState.valueOf(e.getState()),
                e.getTriggerType(),
                e.getTriggerId(),
                jsonToMap(e.getInputs()),
                jsonToMap(e.getOutputs()),
                e.getErrorMessage(),
                e.getStartedAt(),
                e.getEndedAt(),
                e.getCreatedAt(),
                e.getWaitUntil(),
                failureCauseOf(e)
                
        );
    }

    private static FailureCause failureCauseOf(ExecutionEntity e) {
        return e.getFailureTaskId() == null
                ? null
                : new FailureCause(new TaskId(e.getFailureTaskId()), e.getFailureAttempt(), e.getFailureMaxAttempts());
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> jsonToMap(JsonNode node) {
        if (node == null || node.isNull()) return Map.of();
        return mapper.convertValue(node, Map.class);
    }
}
