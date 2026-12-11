package com.afkir.workflow.app.plugin;

import com.afkir.workflow.plugin.meta.PropertyDoc;
import com.afkir.workflow.plugin.meta.Sensitive;
import com.fasterxml.jackson.annotation.JsonAnyGetter;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.github.victools.jsonschema.generator.Option;
import com.github.victools.jsonschema.generator.OptionPreset;
import com.github.victools.jsonschema.generator.SchemaGenerationContext;
import com.github.victools.jsonschema.generator.SchemaGenerator;
import com.github.victools.jsonschema.generator.SchemaGeneratorConfig;
import com.github.victools.jsonschema.generator.SchemaGeneratorConfigBuilder;
import com.github.victools.jsonschema.generator.SchemaKeyword;
import com.github.victools.jsonschema.generator.SchemaVersion;
import com.github.victools.jsonschema.generator.TypeScope;
import com.github.victools.jsonschema.module.jakarta.validation.JakartaValidationModule;
import com.github.victools.jsonschema.module.jakarta.validation.JakartaValidationOption;
import org.springframework.stereotype.Component;

import java.util.Arrays;
import java.util.Map;

@Component
public class PluginSchemaBuilder {

    private final SchemaGenerator generator;
    
    private final ObjectMapper jacksonV2 = new ObjectMapper();

    public PluginSchemaBuilder() {
        var jakartaModule = new JakartaValidationModule(
                JakartaValidationOption.NOT_NULLABLE_FIELD_IS_REQUIRED,
                JakartaValidationOption.INCLUDE_PATTERN_EXPRESSIONS);

        SchemaGeneratorConfig config = new SchemaGeneratorConfigBuilder(
                SchemaVersion.DRAFT_2020_12, OptionPreset.PLAIN_JSON)
                .with(jakartaModule)
                .with(this::registerPluginAnnotations)
                .with(Option.INLINE_ALL_SCHEMAS)
                .build();
        this.generator = new SchemaGenerator(config);
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> buildSchema(Class<?> inputType) {
        JsonNode v2Node = generator.generateSchema(inputType);
        return jacksonV2.convertValue(v2Node, Map.class);
    }

    private void registerPluginAnnotations(SchemaGeneratorConfigBuilder builder) {
        var fieldConfig = builder.forFields();

        fieldConfig.withPropertyNameOverrideResolver(field -> {
            var property = field.getAnnotationConsideringFieldAndGetter(JsonProperty.class);
            return property == null || property.value().isEmpty() ? null : property.value();
        });

        fieldConfig.withIgnoreCheck(field ->
                field.getAnnotationConsideringFieldAndGetter(JsonAnyGetter.class) != null);
        builder.forTypesInGeneral().withAdditionalPropertiesResolver(PluginSchemaBuilder::anyGetterEntries);

        fieldConfig.withDescriptionResolver(field -> {
            if (field.isFakeContainerItemScope()) return null;
            var doc = field.getAnnotationConsideringFieldAndGetter(PropertyDoc.class);
            if (doc == null || doc.description().isBlank()) return null;
            return doc.description();
        });

        fieldConfig.withStringFormatResolver(field -> {
            var doc = field.getAnnotationConsideringFieldAndGetter(PropertyDoc.class);
            if (doc == null || doc.format().isBlank()) return null;
            return doc.format();
        });

        fieldConfig.withDefaultResolver(field -> {
            if (field.isFakeContainerItemScope()) return null;
            var doc = field.getAnnotationConsideringFieldAndGetter(PropertyDoc.class);
            if (doc == null || doc.defaultValue().isBlank()) return null;
            return doc.defaultValue();
        });

        fieldConfig.withInstanceAttributeOverride((node, field, ctx) -> {
            if (field.getAnnotationConsideringFieldAndGetter(Sensitive.class) != null) {
                ((ObjectNode) node).put("x-sensitive", true);
            }
        });
    }

    // A map marked @JsonAnyGetter holds keys not known in advance, such as a Flowable task's child Task ids:
    // its values give the schema of every key the record does not name.
    private static JsonNode anyGetterEntries(TypeScope scope, SchemaGenerationContext context) {
        return Arrays.stream(scope.getType().getErasedType().getDeclaredFields())
                .filter(field -> field.isAnnotationPresent(JsonAnyGetter.class))
                .findFirst()
                .map(field -> {
                    var types = context.getTypeContext();
                    var valueType = types.getTypeParameterFor(types.resolve(field.getGenericType()), Map.class, 1);
                    ObjectNode entries = context.createDefinition(valueType);
                    var doc = field.getAnnotation(PropertyDoc.class);
                    if (doc != null && !doc.description().isBlank()) {
                        entries.put(context.getKeyword(SchemaKeyword.TAG_DESCRIPTION), doc.description());
                    }
                    return (JsonNode) entries;
                })
                .orElse(null);
    }
}
