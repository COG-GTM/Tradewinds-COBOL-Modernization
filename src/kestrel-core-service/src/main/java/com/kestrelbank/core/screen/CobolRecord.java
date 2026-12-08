package com.kestrelbank.core.screen;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A COBOL working-storage record held as its DISPLAY bytes (ISO-8859-1), the way the BMS
 * programs build a business-program COMMAREA. {@link #toMap()} / {@link #merge(Map)} convert to
 * and from the seam's named-field tree with the same rules as the legacy harness
 * ({@code legacy/tools/cobcopy.py}): alphanumerics right-trimmed of spaces and low-values,
 * numbers as numbers, groups as maps, OCCURS as lists, pointers as null.
 */
final class CobolRecord {

    enum Kind { ALPHA, NUM, BINARY, POINTER, GROUP }

    record Item(String name, Kind kind, int size, int scale, boolean signed, int occurs, String dependingOn,
            List<Item> children) {

        int length() {
            return kind == Kind.GROUP ? children.stream().mapToInt(Item::length).sum() * occurs : size;
        }

        int elementLength() {
            return kind == Kind.GROUP ? length() / occurs : size;
        }
    }

    /**
     * One copybook entry: {@code pic} is {@code X(n)}, {@code 9(n)}, {@code 9(n)V9(m)},
     * {@code S9(n)V9(m)}, {@code S9(8) COMP}, {@code POINTER}, empty for a group, or
     * {@code OCCURS n [DEPENDING ON name]} for a table of {@code children}.
     */
    static Item item(String name, String pic, Item... children) {
        Matcher occurs = Pattern.compile("OCCURS (\\d+)(?: DEPENDING ON (\\S+))?").matcher(pic);
        if (pic.isEmpty() || occurs.matches()) {
            return new Item(name, Kind.GROUP, 0, 0, false, pic.isEmpty() ? 1 : Integer.parseInt(occurs.group(1)),
                    pic.isEmpty() ? null : occurs.group(2), List.of(children));
        }
        if (pic.equals("POINTER") || pic.endsWith("COMP")) {
            return new Item(name, pic.equals("POINTER") ? Kind.POINTER : Kind.BINARY, pic.equals("POINTER") ? 8 : 4, 0,
                    true, 1, null, List.of());
        }
        Matcher m = Pattern.compile("(S?)([X9])\\((\\d+)\\)(?:V9\\((\\d+)\\))?").matcher(pic);
        if (!m.matches()) {
            throw new IllegalArgumentException("Unsupported PIC " + pic);
        }
        int scale = m.group(4) == null ? 0 : Integer.parseInt(m.group(4));
        return new Item(name, m.group(2).equals("X") ? Kind.ALPHA : Kind.NUM, Integer.parseInt(m.group(3)) + scale,
                scale, !m.group(1).isEmpty(), 1, null, List.of());
    }

    private record Slot(Item item, int offset) {
    }

    private final Item layout;
    private final byte[] data;
    private final Map<String, Slot> slots = new LinkedHashMap<>();

    private CobolRecord(Item layout) {
        this.layout = layout;
        this.data = new byte[layout.length()];
        index(layout, 0);
    }

    /** {@code INITIALIZE}: alphanumerics to spaces, numerics to zero, pointers to NULL. */
    static CobolRecord initialized(Item layout) {
        CobolRecord r = new CobolRecord(layout);
        r.initialize(layout, 0);
        return r;
    }

    private void index(Item item, int offset) {
        slots.putIfAbsent(item.name(), new Slot(item, offset));
        int o = offset;
        for (Item c : item.children()) {
            index(c, o);
            o += c.length();
        }
    }

    private void initialize(Item item, int offset) {
        switch (item.kind()) {
            case ALPHA -> Arrays.fill(data, offset, offset + item.size(), (byte) ' ');
            case NUM -> Arrays.fill(data, offset, offset + item.size(), (byte) '0');
            case BINARY, POINTER -> Arrays.fill(data, offset, offset + item.size(), (byte) 0);
            case GROUP -> {
                int o = offset;
                for (int k = 0; k < item.occurs(); k++) {
                    for (Item c : item.children()) {
                        initialize(c, o);
                        o += c.length();
                    }
                }
            }
        }
    }

    byte[] bytes() {
        return data.clone();
    }

    /** Field bytes as a string; {@code index} is the 1-based OCCURS subscript of an element field. */
    String str(String name) {
        Slot s = slot(name);
        return new String(data, s.offset(), s.item().length(), StandardCharsets.ISO_8859_1);
    }

    String str(String occursName, int index, String name) {
        int o = elementOffset(occursName, index, name);
        return new String(data, o, slot(name).item().length(), StandardCharsets.ISO_8859_1);
    }

    /** Alphanumeric MOVE: left-justified, space padded, truncated on the right. */
    CobolRecord put(String name, String value) {
        Slot s = slot(name);
        write(s.offset(), s.item().length(), Cobol.alpha(value, s.item().length()));
        return this;
    }

    /** Numeric MOVE into a DISPLAY or COMP field (high-order and low-order truncation). */
    CobolRecord put(String name, BigDecimal value) {
        Slot s = slot(name);
        encodeNumber(s.item(), s.offset(), value);
        return this;
    }

    BigDecimal num(String name) {
        Slot s = slot(name);
        Object v = decodeElement(s.item(), s.offset());
        return v instanceof Number n ? new BigDecimal(n.toString()) : BigDecimal.ZERO;
    }

    BigDecimal num(String occursName, int index, String name) {
        Object v = decodeElement(slot(name).item(), elementOffset(occursName, index, name));
        return v instanceof Number n ? new BigDecimal(n.toString()) : BigDecimal.ZERO;
    }

    private int elementOffset(String occursName, int index, String name) {
        Slot group = slot(occursName);
        return slot(name).offset() + (index - 1) * group.item().elementLength();
    }

    private Slot slot(String name) {
        Slot s = slots.get(name);
        if (s == null) {
            throw new IllegalArgumentException("No field " + name + " in " + layout.name());
        }
        return s;
    }

    private void write(int offset, int length, String chars) {
        byte[] b = chars.getBytes(StandardCharsets.ISO_8859_1);
        System.arraycopy(b, 0, data, offset, Math.min(length, b.length));
    }

    private void encodeNumber(Item item, int offset, BigDecimal value) {
        BigInteger v = value.movePointRight(item.scale()).setScale(0, RoundingMode.DOWN).toBigIntegerExact();
        if (item.kind() == Kind.BINARY) {
            int n = v.intValue();
            data[offset] = (byte) (n >>> 24);
            data[offset + 1] = (byte) (n >>> 16);
            data[offset + 2] = (byte) (n >>> 8);
            data[offset + 3] = (byte) n;
            return;
        }
        String digits = v.abs().toString();
        digits = digits.length() >= item.size() ? digits.substring(digits.length() - item.size())
                : "0".repeat(item.size() - digits.length()) + digits;
        if (item.signed() && v.signum() < 0) {
            digits = digits.substring(0, digits.length() - 1) + (char) (0x70 + digits.charAt(digits.length() - 1) - '0');
        }
        write(offset, item.size(), digits);
    }

    /** The named-field tree of this record, decoded like the legacy harness does. */
    Map<String, Object> toMap() {
        return decodeGroup(layout, 0, new LinkedHashMap<>());
    }

    private Map<String, Object> decodeGroup(Item group, int base, Map<String, Object> ctx) {
        Map<String, Object> out = new LinkedHashMap<>();
        int o = base;
        for (Item c : group.children()) {
            int count = c.occurs();
            if (c.dependingOn() != null && ctx.get(c.dependingOn()) instanceof Number n) {
                count = Math.max(0, Math.min(c.occurs(), n.intValue()));
            }
            if (c.occurs() > 1) {
                List<Object> list = new ArrayList<>();
                for (int k = 0; k < count; k++) {
                    list.add(decodeGroup(c, o + k * c.elementLength(), ctx));
                }
                out.put(c.name(), list);
            } else if (c.kind() == Kind.GROUP) {
                out.put(c.name(), decodeGroup(c, o, ctx));
            } else if (!c.name().equals("FILLER")) {
                Object v = decodeElement(c, o);
                out.put(c.name(), v);
                ctx.put(c.name(), v);
            }
            o += c.length();
        }
        return out;
    }

    private Object decodeElement(Item item, int offset) {
        switch (item.kind()) {
            case POINTER:
                return null;
            case ALPHA:
                return Cobol.rtrim(new String(data, offset, item.size(), StandardCharsets.ISO_8859_1));
            case BINARY:
                long n = ((data[offset] << 24) | ((data[offset + 1] & 0xff) << 16) | ((data[offset + 2] & 0xff) << 8)
                        | (data[offset + 3] & 0xff));
                return scaled(BigInteger.valueOf(n), item.scale());
            default:
                break;
        }
        char[] s = new String(data, offset, item.size(), StandardCharsets.ISO_8859_1).toCharArray();
        boolean negative = false;
        if (item.signed() && s.length > 0) {
            char last = s[s.length - 1];
            if (last >= 0x70 && last <= 0x79) {
                s[s.length - 1] = (char) ('0' + last - 0x70);
                negative = true;
            } else if (last == '}' || last >= 'J' && last <= 'R') {
                s[s.length - 1] = last == '}' ? '0' : (char) ('1' + last - 'J');
                negative = true;
            } else if (last == '{' || last >= 'A' && last <= 'I') {
                s[s.length - 1] = last == '{' ? '0' : (char) ('1' + last - 'A');
            }
        }
        String digits = new String(s);
        if (digits.isEmpty() || !digits.chars().allMatch(Character::isDigit)) {
            return Cobol.rtrim(digits);
        }
        BigInteger v = new BigInteger(digits);
        return scaled(negative ? v.negate() : v, item.scale());
    }

    private static Object scaled(BigInteger v, int scale) {
        return scale == 0 ? (Object) v.longValueExact() : new BigDecimal(v, scale);
    }

    /**
     * Writes a business program's returned COMMAREA tree back into the record. An alphanumeric
     * whose returned value equals this record's trimmed value keeps its bytes (so low-values the
     * called program never touched survive, as they do in shared COMMAREA storage).
     */
    CobolRecord merge(Map<String, ?> tree) {
        mergeGroup(layout, 0, tree);
        return this;
    }

    @SuppressWarnings("unchecked")
    private void mergeGroup(Item group, int base, Map<String, ?> tree) {
        int o = base;
        for (Item c : group.children()) {
            if (tree.containsKey(c.name())) {
                Object v = tree.get(c.name());
                if (c.occurs() > 1 && v instanceof List<?> list) {
                    for (int k = 0; k < Math.min(c.occurs(), list.size()); k++) {
                        if (list.get(k) instanceof Map<?, ?> m) {
                            mergeGroup(c, o + k * c.elementLength(), (Map<String, ?>) m);
                        }
                    }
                } else if (c.kind() == Kind.GROUP && v instanceof Map<?, ?> m) {
                    mergeGroup(c, o, (Map<String, ?>) m);
                } else if (c.kind() != Kind.GROUP) {
                    mergeElement(c, o, v);
                }
            }
            o += c.length();
        }
    }

    private void mergeElement(Item item, int offset, Object v) {
        if (item.kind() == Kind.POINTER) {
            return;
        }
        String current = Cobol.rtrim(new String(data, offset, item.size(), StandardCharsets.ISO_8859_1));
        if (item.kind() == Kind.ALPHA || v instanceof String str && !str.matches("-?\\d+(\\.\\d+)?")) {
            String s = v == null ? "" : v.toString();
            if (!s.equals(current)) {
                write(offset, item.size(), Cobol.alpha(s, item.size()));
            }
            return;
        }
        encodeNumber(item, offset, v == null ? BigDecimal.ZERO : new BigDecimal(v.toString()));
    }
}
