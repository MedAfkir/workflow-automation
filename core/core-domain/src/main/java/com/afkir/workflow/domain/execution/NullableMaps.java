package com.afkir.workflow.domain.execution;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Copies the inputs and outputs of a Task run, where a null value is a valid field, such as
 * the body of an Http Task that received {@code 204 No Content}; {@link Map#copyOf} rejects it.
 */
public final class NullableMaps {

    private NullableMaps() {
    }

    /**
     * An unmodifiable copy of {@code map} that keeps its null values and its iteration order; an
     * empty map when {@code map} is null. The copy is shallow.
     */
    public static Map<String, Object> copyOf(Map<String, Object> map) {
        return map == null ? Map.of() : Collections.unmodifiableMap(new LinkedHashMap<>(map));
    }
}
