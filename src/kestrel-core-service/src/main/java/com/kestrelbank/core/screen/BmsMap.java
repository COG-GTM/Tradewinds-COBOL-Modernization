package com.kestrelbank.core.screen;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * A symbolic BMS map (the {@code xxxI}/{@code xxxO} copybook pair, which share storage): field
 * data in map-source order plus the input length ({@code xxxL}). Unset data is low-values; SEND MAP
 * sends only fields that are not all low-values, exactly like the legacy stub.
 */
final class BmsMap {

    final String map;
    final String mapset;
    private final Map<String, char[]> data = new LinkedHashMap<>();
    private final Map<String, Integer> lengths = new LinkedHashMap<>();

    /** {@code fields}: name, length, name, length, ... as in {@code legacy/build/maps/<map>.map}. */
    BmsMap(String map, String mapset, Object... fields) {
        this.map = map;
        this.mapset = mapset;
        for (int i = 0; i < fields.length; i += 2) {
            data.put((String) fields[i], new char[(Integer) fields[i + 1]]);
            lengths.put((String) fields[i], 0);
        }
    }

    /** {@code MOVE LOW-VALUES TO map}. */
    void clear() {
        data.values().forEach(d -> Arrays.fill(d, Cobol.LOW));
        lengths.replaceAll((k, v) -> 0);
    }

    String get(String field) {
        return new String(field(field));
    }

    int length(String field) {
        return lengths.get(field);
    }

    /** {@code MOVE value TO field}: alphanumeric move (space padded, truncated). */
    void set(String field, String value) {
        char[] d = field(field);
        System.arraycopy(Cobol.alpha(value, d.length).toCharArray(), 0, d, 0, d.length);
    }

    /** RECEIVE MAP of one terminal field: data space padded, length = characters received. */
    void receive(String field, String value) {
        char[] d = field(field);
        String v = value.length() > d.length ? value.substring(0, d.length) : value;
        set(field, v);
        lengths.put(field, v.length());
    }

    boolean has(String field) {
        return data.containsKey(field);
    }

    Map<String, char[]> fields() {
        return data;
    }

    private char[] field(String field) {
        char[] d = data.get(field);
        if (d == null) {
            throw new IllegalArgumentException("No field " + field + " in map " + map);
        }
        return d;
    }
}
