package com.afkir.workflow.plugin.builtin.trigger;

import com.afkir.workflow.plugin.meta.Example;
import com.afkir.workflow.plugin.meta.Plugin;
import com.afkir.workflow.plugin.meta.PropertyDoc;
import com.afkir.workflow.plugin.meta.Sensitive;
import com.afkir.workflow.plugin.trigger.WebhookTrigger;
import org.springframework.stereotype.Component;

import java.util.Map;

@Plugin(
        id = "io.workflowplatform.builtin.Webhook",
        version = "1.0.0",
        title = "Webhook",
        description = "Starts an Execution of the Workflow when a JSON POST request reaches its webhook URL, "
                + "`/api/v1/triggers/webhook/<key>`, which the Workflow's page shows. The Execution's inputs are "
                + "the trigger's `inputs` plus `payload`, the request's JSON body, `headers`, its headers without "
                + "`Authorization` and cookies, and `receivedAt`, when it arrived, as an ISO-8601 instant. The "
                + "request is answered 202 Accepted, with the Execution's id.",
        caution = "Publishing a Workflow does not create its Webhook triggers yet, so there is no webhook URL to "
                + "call ([#120](https://github.com/MedAfkir/workflow-automation/issues/120)). Once it does, a "
                + "trigger with a `signatureSecret` will still refuse correctly signed requests with 401 "
                + "([#121](https://github.com/MedAfkir/workflow-automation/issues/121)).",
        categories = {"trigger", "webhook"},
        examples = @Example(title = "Announce a deployment", code = """
                namespace: demo
                key: on-deploy
                triggers:
                  - id: deployed
                    type: io.workflowplatform.builtin.Webhook
                    config:
                      inputs:
                        environment: production
                tasks:
                  - id: announce
                    type: io.workflowplatform.builtin.Log
                    config:
                      message: "{{ inputs.payload.service }} deployed to {{ inputs.environment }}"
                """)
)
@Component
public class Webhook implements WebhookTrigger<Webhook.Config> {

    public record Config(
            @PropertyDoc(description = "When set, every request must carry an `X-Workflow-Signature` header: the "
                    + "HMAC-SHA256 of the request body, keyed with this secret, in lowercase hexadecimal. A request "
                    + "without it, or with a wrong one, is refused with 401.")
            @Sensitive
            String signatureSecret,
            @PropertyDoc(description = "Workflow inputs every Execution it starts receives. `payload`, `headers` "
                    + "and `receivedAt` replace an input of the same name.")
            Map<String, Object> inputs
    ) {
    }
}
