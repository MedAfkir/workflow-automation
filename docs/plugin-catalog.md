# The plugin catalog

The manual ([MedAfkir/workflow-automation-docs](https://github.com/MedAfkir/workflow-automation-docs)) generates one Reference chapter per task type and trigger from a catalog that this repository writes from its compiled classes:

```
./gradlew :applications:app-api:pluginCatalog
```

It writes `build/catalog/plugins.json`, with neither Spring nor a database. On every push to `develop`, CI writes it again and, when a plugin changed, commits it to `catalog/plugins.json` on the docs repository's `develop`. That step needs the `DOCS_REPO_TOKEN` secret, a fine-grained token with contents: write on the docs repository only; without it the step is skipped.

## Documenting a plugin

Everything a chapter says sits in the plugin's class:

| What | Where |
|---|---|
| Title, description, caution, examples, categories, version, deprecation | `@Plugin` on the class |
| Configuration | The input record (a trigger's config record), one `@PropertyDoc` per component. `@NotNull` and `@NotBlank` make a property required, `@JsonProperty` renames it as Workflows write it, `@Sensitive` marks a secret. |
| Outputs | A Runnable task's output record, a Flowable task's `@Plugin(outputs = …)` record, one `@PropertyDoc` per component. A map component marked `@JsonAnyGetter` stands for keys not known in advance, such as the ids of a Flowable task's child Tasks. |

`PluginCatalogExportTest` fails until every plugin the application registers has a title, a description, an example, and a description for every property of its configuration and outputs, and until every example is a Workflow that parses and gives its Tasks only the configuration their plugins declare.

## Format

The format has a version, `formatVersion`. It goes up when a change could break a reader: a key removed or renamed, or a value that changes meaning. A new key does not raise it.

The file is deterministic: keys sorted at every level, plugins sorted by `id`, two-space indent, LF line endings, a final newline. The same plugins at the same commit give the same bytes.

### Top level

| Key | Type | Value |
|---|---|---|
| `formatVersion` | integer | `1` |
| `source.repository` | string | `MedAfkir/workflow-automation` |
| `source.commit` | string | The commit the catalog was written from. CI leaves it out when it decides whether the catalog changed, so the docs repository gets a commit only when a plugin changed. |
| `plugins` | array | One entry per task type and trigger the application registers. |

### A plugin

| Key | Type | Value |
|---|---|---|
| `id` | string | The `type` a Workflow writes, such as `io.workflowplatform.builtin.Http`. |
| `kind` | string | `RUNNABLE` or `FLOWABLE` for a task type, `TRIGGER` for a trigger. |
| `title` | string | The name readers see, such as `HTTP request`. |
| `description` | string | What it does, in plain sentences. Code is written between backticks, as CommonMark code spans; nothing else is Markdown. |
| `caution` | string or null | What a reader will see go wrong because the application does not yet do what the plugin describes, with a link to the issue that tracks it: one or two sentences whose only Markdown is code spans and links. The change that fixes the issue removes or rewrites it. Null for a plugin that works as described. |
| `categories` | array of strings | Possibly empty. |
| `version` | string | The plugin's own version. |
| `deprecated` | boolean | |
| `replacedBy` | string or null | The `id` of the plugin to use instead. |
| `sourcePath` | string | The class's source file from the repository root, with `/` separators. "Edit this page on GitHub" opens `https://github.com/MedAfkir/workflow-automation/edit/develop/<sourcePath>`. |
| `inputs` | JSON Schema | The `config` the Task or trigger takes. |
| `outputs` | JSON Schema or null | What `{{ outputs.<task id>.… }}` reads once the Task has run. Null for a trigger. |
| `examples` | array | Each one has a `title` and a `code`: a complete Workflow in YAML, ending with a newline. |

### The schemas

`inputs` and `outputs` are JSON Schemas, draft 2020-12, with every definition inlined: there is no `$ref` and no `$defs`. A reader meets these keywords:

- `$schema` at the root, then `type`, `properties`, `required`, `items`, `enum`, `minLength`.
- `format`: `url`, `duration` (an ISO-8601 duration such as `PT30S`) or `date-time` (an ISO-8601 instant).
- `description`, written like a plugin's.
- `default`, always written as a string, whatever the property's type: `"false"`, `"1"`, `"PT30S"`.
- `x-sensitive: true` on a secret: Http's `bearerToken`, Webhook's `signatureSecret`.
- `additionalProperties`, on outputs only today: the schema of the keys not known in advance, whose `description` says what they are. For a ForEach, If or Switch, they are the ids of its child Tasks.
