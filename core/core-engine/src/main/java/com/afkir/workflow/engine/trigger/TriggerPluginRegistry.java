package com.afkir.workflow.engine.trigger;

import com.afkir.workflow.plugin.meta.Plugin;
import com.afkir.workflow.plugin.trigger.PolledTrigger;
import com.afkir.workflow.plugin.trigger.WebhookTrigger;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

@Component
public class TriggerPluginRegistry {

    private static final Logger log = LoggerFactory.getLogger(TriggerPluginRegistry.class);

    private final Map<String, RegisteredPolledTrigger> polled = new HashMap<>();

    private final Map<String, RegisteredWebhookTrigger> webhooks = new HashMap<>();

    @Autowired
    public TriggerPluginRegistry(List<PolledTrigger<?>> polledTriggers, List<WebhookTrigger<?>> webhookTriggers) {
        polledTriggers.forEach(this::registerPolled);
        webhookTriggers.forEach(this::registerWebhook);
        log.info("TriggerPluginRegistry initialized with {} polled and {} webhook triggers",
                polled.size(), webhooks.size());
        Stream.concat(polled.keySet().stream(), webhooks.keySet().stream())
                .sorted()
                .forEach(id -> log.info("  - {}", id));
    }

    private void registerPolled(PolledTrigger<?> trigger) {
        var meta = readPluginAnnotation(trigger.getClass());
        var configType = resolveConfigType(trigger.getClass(), PolledTrigger.class);
        requireNewId(meta.id());
        polled.put(meta.id(), new RegisteredPolledTrigger(meta, trigger, configType));
    }

    private void registerWebhook(WebhookTrigger<?> trigger) {
        var meta = readPluginAnnotation(trigger.getClass());
        var configType = resolveConfigType(trigger.getClass(), WebhookTrigger.class);
        requireNewId(meta.id());
        webhooks.put(meta.id(), new RegisteredWebhookTrigger(meta, trigger, configType));
    }

    private void requireNewId(String id) {
        if (polled.containsKey(id) || webhooks.containsKey(id)) {
            throw new IllegalStateException("Duplicate trigger id: " + id);
        }
    }

    private Plugin readPluginAnnotation(Class<?> clazz) {
        var ann = clazz.getAnnotation(Plugin.class);
        if (ann == null) {
            throw new IllegalStateException(
                    "Class " + clazz.getName() + " must be annotated with @Plugin");
        }
        return ann;
    }

    private Class<?> resolveConfigType(Class<?> triggerClass, Class<?> triggerInterface) {
        for (Type genericInterface : triggerClass.getGenericInterfaces()) {
            if (genericInterface instanceof ParameterizedType pt
                    && pt.getRawType() == triggerInterface) {
                Type configType = pt.getActualTypeArguments()[0];
                if (configType instanceof Class<?> c) return c;
                if (configType instanceof ParameterizedType ptInput
                        && ptInput.getRawType() instanceof Class<?> c) return c;
            }
        }
        throw new IllegalStateException(
                "Cannot resolve config type for " + triggerClass.getName());
    }

    public boolean exists(String type) {
        return polled.containsKey(type);
    }

    public RegisteredPolledTrigger require(String type) {
        var trigger = polled.get(type);
        if (trigger == null) {
            throw new IllegalStateException("No polled trigger registered with id: " + type);
        }
        return trigger;
    }

    public Map<String, RegisteredPolledTrigger> polled() {
        return Map.copyOf(polled);
    }

    public Map<String, RegisteredWebhookTrigger> webhooks() {
        return Map.copyOf(webhooks);
    }

    public record RegisteredPolledTrigger(
            Plugin meta,
            PolledTrigger<?> instance,
            Class<?> configType
    ) {
    }

    public record RegisteredWebhookTrigger(
            Plugin meta,
            WebhookTrigger<?> instance,
            Class<?> configType
    ) {
    }
}
