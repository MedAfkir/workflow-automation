package com.afkir.workflow.app.plugin;

import com.afkir.workflow.app.plugin.PluginDescriptor.PluginKind;
import com.afkir.workflow.engine.plugin.PluginRegistry;
import com.afkir.workflow.engine.trigger.TriggerPluginRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class PluginCatalogServiceTest {

    @Test
    void shouldListTheWebhookTriggerBesideSchedule() {
        List<PluginDescriptor> descriptors;
        try (var context = new AnnotationConfigApplicationContext()) {
            context.scan("com.afkir.workflow.plugin");
            context.register(
                    PluginRegistry.class, TriggerPluginRegistry.class, PluginSchemaBuilder.class,
                    PluginCatalogService.class);
            context.refresh();
            descriptors = context.getBean(PluginCatalogService.class).snapshot().descriptors();
        }

        assertThat(descriptors)
                .filteredOn(descriptor -> descriptor.kind() == PluginKind.TRIGGER)
                .extracting(PluginDescriptor::id)
                .containsExactly("io.workflowplatform.builtin.Schedule", "io.workflowplatform.builtin.Webhook");
    }
}
