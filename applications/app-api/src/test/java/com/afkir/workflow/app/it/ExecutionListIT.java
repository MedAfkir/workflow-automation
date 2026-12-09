package com.afkir.workflow.app.it;

import com.afkir.workflow.domain.execution.Execution;
import com.afkir.workflow.domain.execution.ExecutionId;
import com.afkir.workflow.domain.execution.ExecutionRepository;
import com.afkir.workflow.domain.execution.ExecutionState;
import com.afkir.workflow.domain.execution.FailureCause;
import com.afkir.workflow.domain.namespace.NamespaceKey;
import com.afkir.workflow.domain.task.TaskDefinition;
import com.afkir.workflow.domain.task.TaskId;
import com.afkir.workflow.domain.workflow.Workflow;
import com.afkir.workflow.domain.workflow.WorkflowDefinition;
import com.afkir.workflow.domain.workflow.WorkflowId;
import com.afkir.workflow.domain.workflow.WorkflowRepository;
import com.afkir.workflow.domain.workflow.WorkflowRevision;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;

import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;
import java.util.stream.StreamSupport;

import static com.afkir.workflow.domain.execution.ExecutionState.FAILED;
import static com.afkir.workflow.domain.execution.ExecutionState.KILLED;
import static com.afkir.workflow.domain.execution.ExecutionState.RUNNING;
import static com.afkir.workflow.domain.execution.ExecutionState.SUCCESS;
import static org.assertj.core.api.Assertions.assertThat;

@TestPropertySource(properties = {
        "workflow.dispatcher.enabled=false",
        "workflow.trigger.enabled=false"
})
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class ExecutionListIT extends IntegrationTestBase {

    private static final Instant T0 = Instant.parse("2026-12-01T09:00:00Z");

    @LocalServerPort int port;
    @Autowired WorkflowRepository workflows;
    @Autowired ExecutionRepository executions;
    @Autowired JdbcTemplate jdbc;

    @AfterEach
    void cleanup() {
        truncate(jdbc, "task_run_log", "task_run", "execution", "workflow_revision", "workflow");
    }

    @Test
    void shouldMatchSeveralStatesCommaSeparatedOrRepeated() {
        var sync = seedWorkflow("billing", "sync-invoices");
        var failed = seedExecution(sync, FAILED, 1);
        var killed = seedExecution(sync, KILLED, 2);
        seedExecution(sync, SUCCESS, 3);

        assertThat(listIds("state=FAILED,KILLED")).containsExactly(killed, failed);
        assertThat(listIds("state=FAILED&state=KILLED")).containsExactly(killed, failed);
    }

    @Test
    void shouldStillAcceptASingleStateIgnoringCase() {
        var sync = seedWorkflow("billing", "sync-invoices");
        var failed = seedExecution(sync, FAILED, 1);
        seedExecution(sync, SUCCESS, 2);

        assertThat(listIds("state=failed")).containsExactly(failed);
    }

    @Test
    void shouldFindAFailedExecutionOlderThanTheFiftyMostRecent() {
        var sync = seedWorkflow("billing", "sync-invoices");
        var oldFailure = seedExecution(sync, FAILED, 0);
        for (int minute = 1; minute <= 50; minute++) {
            seedExecution(sync, SUCCESS, minute);
        }

        assertThat(listIds("")).hasSize(50).doesNotContain(oldFailure);
        assertThat(listIds("state=FAILED")).containsExactly(oldFailure);
    }

    @Test
    void shouldAnswer400OnAnUnknownState() {
        var response = get("state=FAILED,BOGUS");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody().get("code").asString()).isEqualTo("INVALID_INPUT");
        assertThat(response.getBody().get("message").asString()).contains("BOGUS", "KILLED");
    }

    @Test
    void shouldMatchAFragmentOfTheWorkflowKeyIgnoringCase() {
        var invoices = seedExecution(seedWorkflow("billing", "sync-invoices"), SUCCESS, 1);
        seedExecution(seedWorkflow("billing", "send-emails"), SUCCESS, 2);

        assertThat(listIds("workflow=INVOICE")).containsExactly(invoices);
    }

    @Test
    void shouldMatchAFragmentOfTheNamespaceIgnoringCase() {
        var billing = seedExecution(seedWorkflow("billing", "sync"), SUCCESS, 1);
        seedExecution(seedWorkflow("marketing", "sync"), SUCCESS, 2);

        assertThat(listIds("namespace=BILL")).containsExactly(billing);
    }

    @Test
    void shouldMatchAFragmentOfTheExecutionIdIgnoringCase() {
        var sync = seedWorkflow("billing", "sync");
        var wanted = seedExecution("0badf00d-0000-4000-8000-000000000001", sync, SUCCESS, "MANUAL", 1);
        seedExecution("00000000-0000-4000-8000-000000000002", sync, SUCCESS, "MANUAL", 2);

        assertThat(listIds("execution=BADF00D")).containsExactly(wanted);
    }

    @Test
    void shouldMatchTheTriggerExactlyIgnoringCase() {
        var sync = seedWorkflow("billing", "sync");
        var scheduled = seedExecution(UUID.randomUUID().toString(), sync, SUCCESS, "SCHEDULE", 1);
        seedExecution(sync, SUCCESS, 2);

        assertThat(listIds("trigger=schedule")).containsExactly(scheduled);
        assertThat(listIds("trigger=SCHED")).isEmpty();
    }

    @Test
    void shouldMatchSearchAgainstTheWorkflowKeyTheNamespaceOrTheExecutionId() {
        var byKey = seedExecution("00000000-0000-4000-8000-000000000001",
                seedWorkflow("ops", "interface-sync"), SUCCESS, "MANUAL", 1);
        var byNamespace = seedExecution("00000000-0000-4000-8000-000000000002",
                seedWorkflow("surface", "export"), SUCCESS, "MANUAL", 2);
        var byId = seedExecution("0000face-0000-4000-8000-000000000003",
                seedWorkflow("ops", "export"), SUCCESS, "MANUAL", 3);
        seedExecution("00000000-0000-4000-8000-000000000004",
                seedWorkflow("ops", "import"), SUCCESS, "MANUAL", 4);

        assertThat(listIds("search=FACE")).containsExactly(byId, byNamespace, byKey);
    }

    @Test
    void shouldMatchWildcardCharactersInAFragmentLiterally() {
        var underscored = seedExecution(seedWorkflow("billing", "sync_invoices"), SUCCESS, 1);
        seedExecution(seedWorkflow("billing", "sync-invoices"), SUCCESS, 2);

        assertThat(listIds("workflow=sync_")).containsExactly(underscored);
        assertThat(listIds("search=%25")).isEmpty();
    }

    @Test
    void shouldCombineParametersWithAnd() {
        var invoices = seedWorkflow("billing", "sync-invoices");
        var emails = seedWorkflow("billing", "send-emails");
        var failedInvoices = seedExecution(invoices, FAILED, 1);
        seedExecution(invoices, SUCCESS, 2);
        seedExecution(emails, FAILED, 3);

        assertThat(listIds("state=FAILED&workflow=invoices&namespace=billing"))
                .containsExactly(failedInvoices);
    }

    @Test
    void shouldListNewestFirstUpToTheLimit() {
        var sync = seedWorkflow("billing", "sync");
        var middle = seedExecution(sync, FAILED, 2);
        var newest = seedExecution(sync, RUNNING, 3);
        var oldest = seedExecution(sync, SUCCESS, 1);

        assertThat(listIds("")).containsExactly(newest, middle, oldest);
        assertThat(listIds("limit=2")).containsExactly(newest, middle);
    }

    @Test
    void shouldReturnTheFailureCauseOfAFailedExecutionAndNullOnTheOthers() {
        var sync = seedWorkflow("billing", "sync-invoices");
        var failed = seedExecution(sync, 1, execution -> execution.failed(
                "Task fetch_billing failed: HTTP 500", new FailureCause(new TaskId("fetch_billing"), 3, 3)));
        var failedBeforeTheMigration = seedExecution(sync, FAILED, 2);
        var killed = seedExecution(sync, 3, Execution::killRequested);
        var succeeded = seedExecution(sync, SUCCESS, 4);

        var listed = listById("");

        var cause = listed.get(failed).path("failureCause");
        assertThat(cause.path("taskId").asString()).isEqualTo("fetch_billing");
        assertThat(cause.path("attempt").asInt()).isEqualTo(3);
        assertThat(cause.path("maxAttempts").asInt()).isEqualTo(3);
        assertThat(List.of(failedBeforeTheMigration, killed, succeeded))
                .allSatisfy(id -> assertThat(listed.get(id).path("failureCause").isNull()).isTrue());
    }

    @Test
    void shouldReturnTheResumeTimeOfASuspendedExecutionAndNullOnTheOthers() {
        var sync = seedWorkflow("billing", "sync-invoices");
        var resumesAt = T0.plus(Duration.ofHours(1));
        var suspended = seedExecution(sync, 1, execution -> execution.started().suspended(resumesAt));
        var queued = seedExecution(sync, ExecutionState.CREATED, 2);
        var resumed = seedExecution(sync, 3, execution -> execution.started().suspended(resumesAt).started());
        var succeeded = seedExecution(sync, SUCCESS, 4);

        var listed = listById("");

        assertThat(listed.get(suspended).path("resumesAt").isString()).isTrue();
        assertThat(Instant.parse(listed.get(suspended).path("resumesAt").asString())).isEqualTo(resumesAt);
        assertThat(List.of(queued, resumed, succeeded))
                .allSatisfy(id -> assertThat(listed.get(id).path("resumesAt").isNull()).isTrue());
    }

    private record SeededWorkflow(WorkflowId id, UUID revisionId) {
    }

    private SeededWorkflow seedWorkflow(String namespace, String key) {
        var workflowId = WorkflowId.generate();
        var revisionId = UUID.randomUUID();
        var namespaceKey = new NamespaceKey(namespace, key);
        workflows.save(new Workflow(workflowId, namespaceKey, revisionId, true, T0, T0));
        var definition = WorkflowDefinition.of(namespaceKey, key, Map.of(), Map.of(),
                List.of(TaskDefinition.of(new TaskId("log"), "io.workflowplatform.builtin.Log", Map.of(), null, null)),
                List.of(), List.of());
        workflows.saveRevision(new WorkflowRevision(revisionId, workflowId, 1, "yaml", definition, "hash", T0));
        return new SeededWorkflow(workflowId, revisionId);
    }

    private String seedExecution(SeededWorkflow workflow, ExecutionState state, int createdAtMinute) {
        return seedExecution(UUID.randomUUID().toString(), workflow, state, "MANUAL", createdAtMinute);
    }

    private String seedExecution(SeededWorkflow workflow, int createdAtMinute, UnaryOperator<Execution> ending) {
        return seedExecution(UUID.randomUUID().toString(), workflow, "MANUAL", createdAtMinute, ending);
    }

    private String seedExecution(String id, SeededWorkflow workflow, ExecutionState state,
                                 String triggerType, int createdAtMinute) {
        return seedExecution(id, workflow, triggerType, createdAtMinute, execution -> execution.withState(state));
    }

    /** Seeds a CREATED Execution brought to its state by {@code ending}, such as {@code Execution::killRequested}. */
    private String seedExecution(String id, SeededWorkflow workflow, String triggerType, int createdAtMinute,
                                 UnaryOperator<Execution> ending) {
        executions.save(ending.apply(new Execution(
                new ExecutionId(UUID.fromString(id)), workflow.id(), workflow.revisionId(), ExecutionState.CREATED,
                triggerType, null, Map.of(), Map.of(), null, null, null,
                T0.plus(Duration.ofMinutes(createdAtMinute)), null, null)));
        return id;
    }

    private List<String> listIds(String query) {
        return list(query).stream().map(item -> item.get("id").asString()).toList();
    }

    private Map<String, JsonNode> listById(String query) {
        return list(query).stream().collect(Collectors.toMap(item -> item.get("id").asString(), item -> item));
    }

    private List<JsonNode> list(String query) {
        var response = get(query);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        return StreamSupport.stream(response.getBody().spliterator(), false).toList();
    }

    private ResponseEntity<JsonNode> get(String query) {
        var uri = "http://localhost:" + port + "/api/v1/executions" + (query.isEmpty() ? "" : "?" + query);
        return RestClient.create().get()
                .uri(URI.create(uri))
                .retrieve()
                .onStatus(status -> true, (request, response) -> { })
                .toEntity(JsonNode.class);
    }
}
