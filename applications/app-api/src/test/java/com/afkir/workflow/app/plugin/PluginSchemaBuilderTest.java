package com.afkir.workflow.app.plugin;

import com.afkir.workflow.plugin.builtin.task.If;
import com.afkir.workflow.plugin.builtin.task.Switch;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class PluginSchemaBuilderTest {

    private final PluginSchemaBuilder builder = new PluginSchemaBuilder();

    @Test
    void shouldNameTheBranchesOfIfAndSwitchAsWorkflowsWriteThem() {
        assertThat(properties(builder.buildSchema(If.Input.class)))
                .containsOnlyKeys("condition", "then", "else");
        assertThat(properties(builder.buildSchema(Switch.Input.class)))
                .containsOnlyKeys("value", "cases", "default");
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> properties(Map<String, Object> schema) {
        return (Map<String, Object>) schema.get("properties");
    }
}
