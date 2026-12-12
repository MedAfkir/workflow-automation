package com.afkir.workflow.plugin.trigger;

/**
 * A trigger that starts an Execution when an HTTP request reaches its webhook URL. The API receives the request,
 * so the plugin only declares its configuration, {@code C}.
 */
public interface WebhookTrigger<C> {
}
