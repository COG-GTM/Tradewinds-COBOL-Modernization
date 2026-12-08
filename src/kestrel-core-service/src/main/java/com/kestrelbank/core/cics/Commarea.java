package com.kestrelbank.core.cics;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * A COMMAREA as named fields, the same nested structure the legacy transcripts use
 * (copybook group names map to nested maps, OCCURS to lists). Alphanumeric fields are strings,
 * numeric fields are numbers. Missing fields read as spaces / zero, like an initialised COBOL area.
 */
public final class Commarea {

    private final Map<String, Object> fields;

    public Commarea() {
        this(new LinkedHashMap<>());
    }

    public Commarea(Map<String, Object> fields) {
        this.fields = fields;
    }

    public static Commarea copyOf(Map<String, ?> source) {
        return new Commarea(deepCopy(source));
    }

    public Map<String, Object> asMap() {
        return fields;
    }

    public Object get(String... path) {
        Object node = fields;
        for (String key : path) {
            if (!(node instanceof Map<?, ?> map)) {
                return null;
            }
            node = map.get(key);
        }
        return node;
    }

    public String getString(String... path) {
        Object v = get(path);
        return v == null ? "" : v.toString();
    }

    public BigDecimal getNumber(String... path) {
        Object v = get(path);
        if (v == null || v.toString().isBlank()) {
            return BigDecimal.ZERO;
        }
        return v instanceof BigDecimal b ? b : new BigDecimal(v.toString().trim());
    }

    /** Sets a field, creating intermediate groups as needed. */
    @SuppressWarnings("unchecked")
    public Commarea set(Object value, String... path) {
        Map<String, Object> node = fields;
        for (int i = 0; i < path.length - 1; i++) {
            node = (Map<String, Object>) node.computeIfAbsent(path[i], k -> new LinkedHashMap<>());
        }
        node.put(path[path.length - 1], value);
        return this;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> deepCopy(Map<String, ?> source) {
        Map<String, Object> copy = new LinkedHashMap<>();
        source.forEach((k, v) -> copy.put(k, v instanceof Map<?, ?> m ? deepCopy((Map<String, ?>) m)
                : v instanceof List<?> l ? copyList(l) : v));
        return copy;
    }

    @SuppressWarnings("unchecked")
    private static List<Object> copyList(List<?> list) {
        List<Object> copy = new ArrayList<>();
        list.forEach(v -> copy.add(v instanceof Map<?, ?> m ? deepCopy((Map<String, ?>) m)
                : v instanceof List<?> l ? copyList(l) : v));
        return copy;
    }

    @Override
    public String toString() {
        return fields.toString();
    }
}
