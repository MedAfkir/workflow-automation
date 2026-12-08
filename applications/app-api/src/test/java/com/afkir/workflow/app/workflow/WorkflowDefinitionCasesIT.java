package com.afkir.workflow.app.workflow;

import com.afkir.workflow.app.it.IntegrationTestBase;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import org.assertj.core.groups.Tuple;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.client.RestTestClient;
import tools.jackson.dataformat.yaml.YAMLMapper;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

@TestPropertySource(properties = {
        "workflow.dispatcher.enabled=false",
        "workflow.trigger.enabled=false"
})
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class WorkflowDefinitionCasesIT extends IntegrationTestBase {

    private static final YAMLMapper YAML = YAMLMapper.builder().build();

    @LocalServerPort int port;
    @Autowired JdbcTemplate jdbc;

    private RestTestClient client;

    @BeforeEach
    void connect() {
        client = RestTestClient.bindToServer().baseUrl("http://localhost:" + port).build();
    }

    @AfterEach
    void cleanup() {
        truncate(jdbc, "workflow_revision", "workflow");
    }

    static Stream<DefinitionCase> cases() {
        // Gradle passes the file and declares it as a test input, so editing only the cases reruns this test.
        var path = System.getProperty("workflow.definition-cases", "../../testdata/workflow-definition/cases.yaml");
        return YAML.readValue(Path.of(path).toFile(), DefinitionCases.class).cases().stream();
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("cases")
    void shouldJudgeEachCaseAndResolveItsDependenciesAsItStates(DefinitionCase definitionCase) {
        var yaml = YAML.writeValueAsString(definitionCase.workflow());

        var published = client.post().uri("/api/v1/workflows")
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("yaml", yaml))
                .exchange();

        switch (definitionCase.verdict()) {
            case INVALID -> published.expectStatus().isBadRequest();
            case VALID -> {
                var created = published.expectStatus().isCreated()
                        .expectBody(WorkflowDetail.class).returnResult().getResponseBody();
                var updated = client.put().uri("/api/v1/workflows/{id}", created.id())
                        .contentType(MediaType.APPLICATION_JSON)
                        .body(Map.of("yaml", yaml))
                        .exchange()
                        .expectStatus().isOk()
                        .expectBody(WorkflowDetail.class).returnResult().getResponseBody();
                var read = client.get().uri("/api/v1/workflows/{id}", created.id())
                        .exchange()
                        .expectStatus().isOk()
                        .expectBody(WorkflowDetail.class).returnResult().getResponseBody();

                assertThat(read.tasks())
                        .extracting(WorkflowTask::id, WorkflowTask::type, WorkflowTask::explicitDependencies)
                        .containsExactlyElementsOf(declaredTasks(definitionCase));
                assertThat(dependenciesById(read.tasks())).containsExactlyEntriesOf(definitionCase.dependencies());
                assertThat(created.tasks()).isEqualTo(read.tasks());
                assertThat(updated.tasks()).isEqualTo(read.tasks());
            }
        }
    }

    private static Map<String, List<String>> dependenciesById(List<WorkflowTask> tasks) {
        var dependencies = new LinkedHashMap<String, List<String>>();
        tasks.forEach(task -> dependencies.put(task.id(), task.dependsOn()));
        return dependencies;
    }

    private static List<Tuple> declaredTasks(DefinitionCase definitionCase) {
        var workflow = YAML.convertValue(definitionCase.workflow(), CaseWorkflow.class);
        return workflow.tasks().stream()
                .map(task -> tuple(task.id(), task.type(), task.dependsOn() != null))
                .toList();
    }

    record DefinitionCases(List<DefinitionCase> cases) {
    }

    record DefinitionCase(
            String name,
            Verdict verdict,
            Map<String, Object> workflow,
            Map<String, List<String>> dependencies) {

        @Override
        public String toString() {
            return name;
        }
    }

    enum Verdict {
        @JsonProperty("valid") VALID,
        @JsonProperty("invalid") INVALID
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record CaseWorkflow(List<CaseTask> tasks) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record CaseTask(String id, String type, List<String> dependsOn) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record WorkflowDetail(UUID id, List<WorkflowTask> tasks) {
    }

    record WorkflowTask(String id, String type, List<String> dependsOn, boolean explicitDependencies) {
    }
}
