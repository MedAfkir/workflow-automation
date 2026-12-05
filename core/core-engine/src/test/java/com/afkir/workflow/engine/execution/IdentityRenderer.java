package com.afkir.workflow.engine.execution;

import com.afkir.workflow.engine.templating.TemplateRenderer;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Resolves {@code {{ a.b }}} placeholders by plain map lookup. */
final class IdentityRenderer implements TemplateRenderer {

    private static final Pattern TPL = Pattern.compile("\\{\\{\\s*([\\w.]+)\\s*}}");

    @Override
    public Map<String, Object> resolve(Map<String, Object> config, Map<String, Object> ctx) {
        var out = new LinkedHashMap<String, Object>();
        for (var e : config.entrySet()) out.put(e.getKey(), resolveVal(e.getValue(), ctx));
        return out;
    }

    private Object resolveVal(Object v, Map<String, Object> ctx) {
        if (v instanceof String s) {
            var m = TPL.matcher(s);
            var sb = new StringBuilder();
            while (m.find()) {
                Object cur = ctx;
                for (var part : m.group(1).split("\\.")) {
                    if (cur instanceof Map<?, ?> map) cur = map.get(part);
                    else { cur = null; break; }
                }
                m.appendReplacement(sb, Matcher.quoteReplacement(String.valueOf(cur)));
            }
            m.appendTail(sb);
            return sb.toString();
        }
        if (v instanceof List<?> l) {
            var out = new ArrayList<Object>(l.size());
            for (var x : l) out.add(resolveVal(x, ctx));
            return out;
        }
        if (v instanceof Map<?, ?> m) {
            @SuppressWarnings("unchecked")
            var out = resolve((Map<String, Object>) m, ctx);
            return out;
        }
        return v;
    }
}
