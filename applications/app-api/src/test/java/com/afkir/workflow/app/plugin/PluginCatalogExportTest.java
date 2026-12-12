package com.afkir.workflow.app.plugin;

import com.afkir.workflow.app.plugin.PluginCatalogExport.Catalog;
import com.afkir.workflow.app.plugin.PluginCatalogExport.Entry;
import com.afkir.workflow.app.plugin.PluginDescriptor.PluginKind;
import com.afkir.workflow.engine.plugin.PluginRegistry;
import com.afkir.workflow.engine.trigger.TriggerPluginRegistry;
import com.afkir.workflow.infra.yaml.WorkflowYamlParser;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import tools.jackson.databind.json.JsonMapper;

import java.io.File;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

class PluginCatalogExportTest {

    private static final Path REPOSITORY_ROOT = Path.of(System.getProperty("workflow.repository-root"));

    private static final List<Path> SOURCE_ROOTS =
            Arrays.stream(System.getProperty("workflow.source-roots").split(File.pathSeparator)).map(Path::of).toList();

    private final PluginCatalogExport export = new PluginCatalogExport(REPOSITORY_ROOT, SOURCE_ROOTS);

    @Test
    void shouldListEveryPluginTheApplicationRegisters() {
        Set<String> registered;
        try (var context = new AnnotationConfigApplicationContext()) {
            context.scan("com.afkir.workflow.plugin");
            context.register(PluginRegistry.class, TriggerPluginRegistry.class);
            context.refresh();
            var triggers = context.getBean(TriggerPluginRegistry.class);
            registered = Stream.of(
                            context.getBean(PluginRegistry.class).all().keySet(),
                            triggers.polled().keySet(),
                            triggers.webhooks().keySet())
                    .flatMap(Set::stream)
                    .collect(Collectors.toSet());
        }

        assertThat(catalog().plugins())
                .extracting(Entry::id)
                .containsExactlyInAnyOrderElementsOf(registered)
                .contains("io.workflowplatform.builtin.Webhook");
    }

    @Test
    void shouldDescribeTheOutputsOfChildTasksAsKeysNamedAfterThem() {
        var outputs = plugin(catalog(), "io.workflowplatform.builtin.ForEach").outputs();

        assertThat(properties(outputs)).isEmpty();
        assertThat(outputs.get("additionalProperties"))
                .isEqualTo(Map.of(
                        "type", "array",
                        "items", Map.of("type", "object"),
                        "description", "Under the id of each of its Tasks, a list with one entry per Iteration, in "
                                + "order: that Task's outputs in the Iteration, or null where it did not succeed."));
    }

    @Test
    void shouldWriteKeysAndPluginsSortedSoTheSameCatalogGivesTheSameBytes() {
        var json = PluginCatalogExport.toJson(catalog());

        assertThat(PluginCatalogExport.toJson(catalog())).isEqualTo(json);
        assertThat(json).doesNotContain("\r").endsWith("}\n");
        var written = JsonMapper.builder().build().readValue(json, Map.class);
        assertKeysSorted(written);
        assertThat((List<?>) written.get("plugins"))
                .extracting(plugin -> (String) ((Map<?, ?>) plugin).get("id"))
                .isSorted();
    }

    @Test
    void shouldDocumentEveryPluginForItsReferenceChapter() {
        assertThat(catalog().plugins()).allSatisfy(plugin -> {
            assertThat(plugin.title()).as(plugin.id()).isNotBlank();
            assertThat(plugin.description()).as(plugin.id()).isNotBlank();
            assertThat(plugin.examples()).as(plugin.id()).isNotEmpty();
            assertThat(REPOSITORY_ROOT.resolve(plugin.sourcePath())).isRegularFile();
            assertDescribed(plugin.id() + " inputs", plugin.inputs());
            if (plugin.kind() != PluginKind.TRIGGER) {
                assertThat(plugin.outputs()).as(plugin.id() + " outputs").isNotNull();
                assertDescribed(plugin.id() + " outputs", plugin.outputs());
            }
        });
    }

    @Test
    void shouldCautionReadersOnTheTriggersThatDoNotWorkYet() {
        var catalog = catalog();

        assertThat(plugin(catalog, "io.workflowplatform.builtin.Schedule").caution())
                .contains("https://github.com/MedAfkir/workflow-automation/issues/120");
        assertThat(plugin(catalog, "io.workflowplatform.builtin.Webhook").caution())
                .contains(
                        "https://github.com/MedAfkir/workflow-automation/issues/120",
                        "https://github.com/MedAfkir/workflow-automation/issues/121");
    }

    @Test
    void shouldWriteEveryCautionAsOneTrimmedLine() {
        assertThat(catalog().plugins())
                .extracting(Entry::caution)
                .filteredOn(Objects::nonNull)
                .isNotEmpty()
                .allSatisfy(caution -> assertThat(caution)
                        .isNotBlank()
                        .isEqualTo(caution.strip())
                        .doesNotContain("\n", "\r"));
    }

    @Test
    void shouldGiveTheTasksOfEveryExampleOnlyTheConfigTheirPluginsDeclare() {
        var catalog = catalog();
        var parser = new WorkflowYamlParser();

        for (var plugin : catalog.plugins()) {
            for (var example : plugin.examples()) {
                var definition = parser.parse(example.code());
                var tasks = new ArrayList<Map.Entry<String, Map<?, ?>>>();
                Stream.concat(definition.tasks().stream(), definition.triggers().stream())
                        .forEach(task -> collectTasks(Map.of("type", task.type(), "config", task.config()), tasks));

                assertThat(tasks).as(example.title()).extracting(Map.Entry::getKey).contains(plugin.id());
                for (var task : tasks) {
                    assertThat(properties(plugin(catalog, task.getKey()).inputs()))
                            .as(example.title() + ", a task of type " + task.getKey())
                            .containsKeys(task.getValue().keySet().toArray(String[]::new));
                }
            }
        }
    }

    private Catalog catalog() {
        return export.catalog(PluginCatalogExport.discoverPlugins(), "0123456789abcdef0123456789abcdef01234567");
    }

    private static Entry plugin(Catalog catalog, String id) {
        return catalog.plugins().stream().filter(plugin -> plugin.id().equals(id)).findFirst().orElseThrow();
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> properties(Map<String, Object> schema) {
        return (Map<String, Object>) schema.getOrDefault("properties", Map.of());
    }

    private static void assertDescribed(String what, Map<String, Object> schema) {
        assertThat(properties(schema)).as(what).allSatisfy((name, property) ->
                assertThat(((Map<?, ?>) property).get("description")).as(what + ": " + name).isNotNull());
        if (schema.get("additionalProperties") instanceof Map<?, ?> otherKeys) {
            assertThat(otherKeys.get("description")).as(what + ": other keys").isNotNull();
        }
    }

    private static void assertKeysSorted(Object value) {
        if (value instanceof Map<?, ?> map) {
            assertThat(map.keySet().stream().map(String.class::cast).toList()).isSorted();
            map.values().forEach(PluginCatalogExportTest::assertKeysSorted);
        } else if (value instanceof List<?> list) {
            list.forEach(PluginCatalogExportTest::assertKeysSorted);
        }
    }

    private static void collectTasks(Object value, List<Map.Entry<String, Map<?, ?>>> tasks) {
        if (value instanceof Map<?, ?> map) {
            if (map.get("type") instanceof String type && map.get("config") instanceof Map<?, ?> config) {
                tasks.add(Map.entry(type, config));
            }
            map.values().forEach(nested -> collectTasks(nested, tasks));
        } else if (value instanceof List<?> list) {
            list.forEach(nested -> collectTasks(nested, tasks));
        }
    }
}
