package com.afkir.workflow.infra.persistence.execution;

import io.hypersistence.utils.hibernate.type.json.JsonBinaryType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;
import org.hibernate.annotations.Type;
import tools.jackson.databind.JsonNode;

import java.io.Serializable;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

@Entity
@Table(name = "task_run_attempt")
@IdClass(TaskRunAttemptEntity.Key.class)
public class TaskRunAttemptEntity {

    @Id
    @Column(name = "task_run_id")
    private UUID taskRunId;

    @Id
    @Column(name = "number")
    private int number;

    @Column(nullable = false, length = 32)
    private String state;

    @Type(JsonBinaryType.class)
    @Column(columnDefinition = "jsonb")
    private JsonNode inputs;

    @Type(JsonBinaryType.class)
    @Column(columnDefinition = "jsonb")
    private JsonNode outputs;

    @Column(name = "error_message", columnDefinition = "TEXT")
    private String errorMessage;

    @Column(name = "error_code", length = 64)
    private String errorCode;

    @Column(name = "earliest_start_at")
    private Instant earliestStartAt;

    @Column(name = "started_at")
    private Instant startedAt;

    @Column(name = "ended_at")
    private Instant endedAt;

    protected TaskRunAttemptEntity() {
    }

    TaskRunAttemptEntity(UUID taskRunId, int number) {
        this.taskRunId = taskRunId;
        this.number = number;
    }

    public UUID getTaskRunId() { return taskRunId; }

    public int getNumber() { return number; }

    public String getState() { return state; }
    public void setState(String state) { this.state = state; }

    public JsonNode getInputs() { return inputs; }
    public void setInputs(JsonNode inputs) { this.inputs = inputs; }

    public JsonNode getOutputs() { return outputs; }
    public void setOutputs(JsonNode outputs) { this.outputs = outputs; }

    public String getErrorMessage() { return errorMessage; }
    public void setErrorMessage(String errorMessage) { this.errorMessage = errorMessage; }

    public String getErrorCode() { return errorCode; }
    public void setErrorCode(String errorCode) { this.errorCode = errorCode; }

    public Instant getEarliestStartAt() { return earliestStartAt; }
    public void setEarliestStartAt(Instant earliestStartAt) { this.earliestStartAt = earliestStartAt; }

    public Instant getStartedAt() { return startedAt; }
    public void setStartedAt(Instant startedAt) { this.startedAt = startedAt; }

    public Instant getEndedAt() { return endedAt; }
    public void setEndedAt(Instant endedAt) { this.endedAt = endedAt; }

    public static class Key implements Serializable {
        private UUID taskRunId;
        private int number;

        protected Key() {
        }

        @Override
        public boolean equals(Object other) {
            return other instanceof Key key && number == key.number && Objects.equals(taskRunId, key.taskRunId);
        }

        @Override
        public int hashCode() {
            return Objects.hash(taskRunId, number);
        }
    }
}
