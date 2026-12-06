package com.afkir.workflow.app.it;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;

import javax.sql.DataSource;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

/** Migrates a schema of its own, so that rows saved before V4 can be written first. */
@TestPropertySource(properties = {
        "workflow.dispatcher.enabled=false",
        "workflow.trigger.enabled=false"
})
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class TaskRunAttemptMigrationIT extends IntegrationTestBase {

    private static final String SCHEMA = "task_run_attempt_migration";

    @Autowired DataSource dataSource;
    @Autowired JdbcTemplate jdbc;

    @AfterEach
    void dropSchema() {
        jdbc.execute("DROP SCHEMA IF EXISTS " + SCHEMA + " CASCADE");
    }

    @Test
    void shouldTurnEveryTaskRunThatRanIntoTheSingleAttemptOfItsTaskRun() {
        migrateTo("3");
        var executionId = UUID.randomUUID();
        jdbc.update("INSERT INTO " + SCHEMA + ".execution (id, workflow_id, workflow_revision_id, state)"
                + " VALUES (?, ?, ?, 'RUNNING')", executionId, UUID.randomUUID(), UUID.randomUUID());
        var firstAttempt = insertTaskRun(executionId, "fetch", 1, "FAILED", 1,
                "{\"url\": \"https://example.org\"}", "{}", "FLAKY");
        var retry = insertTaskRun(executionId, "fetch", 2, "SUCCESS", 2,
                "{\"url\": \"https://example.org\"}", "{\"status\": 200}", null);
        var waiting = insertTaskRun(executionId, "wait", 3, "WAITING", 1,
                "{}", "{\"until\": \"2026-12-05T12:01:00Z\"}", null);
        var running = insertTaskRun(executionId, "log", 4, "RUNNING", 1, "{}", "{}", null);
        insertTaskRun(executionId, "item", 5, "PENDING", 1, "{}", "{}", null);
        insertTaskRun(executionId, "skipped", 6, "SKIPPED", 1, "{}", "{}", null);

        migrateTo("4");

        var attempts = jdbc.queryForList("SELECT task_run_id, number, state, error_code,"
                + " inputs ->> 'url' AS url, outputs::text AS outputs"
                + " FROM " + SCHEMA + ".task_run_attempt ORDER BY number, state");
        assertThat(attempts)
                .extracting(row -> row.get("task_run_id"), row -> row.get("number"), row -> row.get("state"),
                        row -> row.get("error_code"), row -> row.get("url"), row -> row.get("outputs"))
                .containsExactlyInAnyOrder(
                        tuple(firstAttempt, 1, "FAILED", "FLAKY", "https://example.org", "{}"),
                        tuple(retry, 2, "SUCCESS", null, "https://example.org", "{\"status\": 200}"),
                        tuple(waiting, 1, "SUCCESS", null, null, "{\"until\": \"2026-12-05T12:01:00Z\"}"),
                        tuple(running, 1, "RUNNING", null, null, "{}"));
    }

    private UUID insertTaskRun(UUID executionId, String taskId, int sequence, String state, int attempt,
                               String inputs, String outputs, String errorCode) {
        var id = UUID.randomUUID();
        jdbc.update("INSERT INTO " + SCHEMA + ".task_run (id, execution_id, task_id, task_type, sequence,"
                        + " state, attempt, inputs, outputs, error_code, started_at, ended_at)"
                        + " VALUES (?, ?, ?, 'test.Type', ?, ?, ?, ?::jsonb, ?::jsonb, ?, now(), now())",
                id, executionId, taskId, sequence, state, attempt, inputs, outputs, errorCode);
        return id;
    }

    private void migrateTo(String version) {
        Flyway.configure()
                .dataSource(dataSource)
                .schemas(SCHEMA)
                .locations("classpath:db/migration")
                .target(version)
                .load()
                .migrate();
    }
}
