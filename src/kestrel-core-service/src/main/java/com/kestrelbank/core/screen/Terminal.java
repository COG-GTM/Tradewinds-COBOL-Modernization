package com.kestrelbank.core.screen;

import com.kestrelbank.core.cics.CicsAbend;
import com.kestrelbank.core.cics.Commarea;
import com.kestrelbank.core.cics.ProgramResult;
import com.kestrelbank.core.cics.TaskContext;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The 3270 side of one pseudo-conversational task: the attention key ({@code EIBAID}), the
 * COMMAREA passed by the previous {@code RETURN TRANSID}, the keyed map fields, and the screen
 * events written for SEND MAP / SEND TEXT / SEND CONTROL / RETURN, in the legacy stub's format.
 *
 * <p>Terminal input is a {@link Commarea} tree: {@code aid} (ENTER, CLEAR, PA1-3, PF1-PF12),
 * {@code commarea} (the COMMAREA bytes as an ISO-8859-1 string) and {@code map_fields}
 * (field name to keyed value), the shape of a recorded {@code term} transcript's input.
 */
final class Terminal {

    static final char ENTER = '\'';
    static final char CLEAR = '_';
    static final char PA1 = '%';
    static final char PA2 = '>';
    static final char PA3 = ',';
    static final char PF3 = '3';
    static final char PF5 = '5';
    static final char PF10 = ':';
    static final char PF12 = '@';

    /** Ends the task: thrown by {@code RETURN} so control never falls through, as in CICS. */
    static final class Return extends RuntimeException {
        Return() {
            super(null, null, false, false);
        }
    }

    final TaskContext task;
    final char aid;
    /** {@code EIBCALEN}. */
    final int calen;
    /** {@code EIBTRNID}: the transaction the task was started under (the harness default is CBSA). */
    final String transid;
    private final String commarea;
    private final Map<?, ?> mapFields;

    Terminal(TaskContext task, Commarea input) {
        this.task = task;
        String aidName = input.getString("aid");
        char a = ENTER;
        if ("CLEAR".equals(aidName) || "PA1".equals(aidName) || "PA2".equals(aidName) || "PA3".equals(aidName)) {
            a = "CLEAR".equals(aidName) ? CLEAR : "PA1".equals(aidName) ? PA1 : "PA2".equals(aidName) ? PA2 : PA3;
        } else if (aidName != null && aidName.startsWith("PF")) {
            Matcher digits = Pattern.compile("\\s*([+-]?\\d+).*", Pattern.DOTALL).matcher(aidName.substring(2));
            BigInteger k = digits.matches() ? new BigInteger(digits.group(1)) : BigInteger.ZERO;
            a = k.signum() > 0 && k.compareTo(BigInteger.valueOf(12)) <= 0 ? "123456789:#@".charAt(k.intValue() - 1) : ENTER;
        }
        this.aid = a;
        String ca = input.get("commarea") == null ? "" : input.getString("commarea");
        this.calen = ca.length();
        this.commarea = ca;
        this.mapFields = input.get("map_fields") instanceof Map<?, ?> m ? m : Map.of();
        this.transid = input.get("transid") == null ? "CBSA" : input.getString("transid");
    }

    /** {@code DFHCOMMAREA(from:length)} (1-based), low-values beyond {@code EIBCALEN}. */
    String commarea(int from, int length) {
        StringBuilder b = new StringBuilder();
        for (int i = from - 1; i < from - 1 + length; i++) {
            b.append(i < commarea.length() ? commarea.charAt(i) : Cobol.LOW);
        }
        return b.toString();
    }

    /** {@code RECEIVE MAP INTO}: clears the map, fills keyed fields; false is MAPFAIL. */
    boolean receive(BmsMap map) {
        map.clear();
        int got = 0;
        for (Map.Entry<?, ?> e : mapFields.entrySet()) {
            if (map.has(String.valueOf(e.getKey()))) {
                map.receive(String.valueOf(e.getKey()), String.valueOf(e.getValue()));
                got++;
            }
        }
        task.event("RECEIVE_MAP", map.map, map.mapset, String.valueOf(got));
        return got > 0;
    }

    /** {@code SEND MAP}; {@code options} in the stub's order (ERASE DATAONLY MAPONLY CURSOR ALARM FREEKB). */
    void send(BmsMap map, String... options) {
        task.event("SEND_MAP", map.map, map.mapset, String.join(" ", options) + " ");
        if (List.of(options).contains("MAPONLY")) {
            return;
        }
        map.fields().forEach((name, data) -> {
            if (!new String(data).chars().allMatch(c -> c == Cobol.LOW)) {
                task.event("FIELD", name, Cobol.escape(new String(data)));
            }
        });
    }

    void sendText(String text) {
        task.event("SEND_TEXT", "ERASE", Cobol.escape(text));
    }

    void sendControlErase() {
        task.event("SEND_CONTROL", "ERASE");
    }

    /** {@code RETURN TRANSID(transid) COMMAREA(commarea)}; length = the COMMAREA's length. */
    void returnTransid(String transid, String commareaOut) {
        task.event("RETURN_TRANSID", transid, "", String.valueOf(commareaOut.length()));
        task.event("RETURN_COMMAREA", "-", Cobol.escape(commareaOut));
        throw new Return();
    }

    /** {@code RETURN TRANSID(transid) IMMEDIATE} with no COMMAREA. */
    void returnImmediate(String transid) {
        task.event("RETURN_TRANSID", transid, "IMMEDIATE", "0");
        throw new Return();
    }

    /** Plain {@code RETURN}: the conversation ends. */
    void end() {
        throw new Return();
    }

    /** {@code LINK PROGRAM COMMAREA(record)}: the record is updated with the program's COMMAREA. */
    void link(String program, CobolRecord record) {
        ProgramResult r = task.link(program, Commarea.copyOf(record.toMap()), record.bytes().length);
        if (r.abend() != null) {
            throw new CicsAbend(r.abend().code(), r.abend().program());
        }
        record.merge(r.commarea().asMap());
    }

    /**
     * The legacy RECEIVE MAP failure path (MAPFAIL, EIBRESP 36): ABNDINFO filled as the COBOL does
     * (ASKTIME ABSTIME key, DD/MM/YYYY date, time strung as HH:MM:MM) and LINKed to ABNDPROC, then
     * ABEND HBNK. {@code failure} is the program's own FREEFORM prefix.
     */
    CicsAbend mapFail(String failure) {
        String program = task.currentProgram();
        LocalDateTime now = task.clock().localNow();
        Map<String, Object> key = new LinkedHashMap<>();
        key.put("ABND-UTIME-KEY", task.clock().now().toEpochMilli() + 2_208_988_800_000L);
        key.put("ABND-TASKNO-KEY", task.taskNumber() % 10_000);
        Map<String, Object> info = new LinkedHashMap<>();
        info.put("ABND-VSAM-KEY", key);
        info.put("ABND-APPLID", "CBSAHARN");
        info.put("ABND-TRANID", transid);
        info.put("ABND-DATE", now.format(DateTimeFormatter.ofPattern("dd/MM/yyyy")));
        info.put("ABND-TIME", now.format(DateTimeFormatter.ofPattern("HH:mm:mm")));
        info.put("ABND-CODE", "HBNK");
        info.put("ABND-PROGRAM", program);
        info.put("ABND-RESPCODE", 36);
        info.put("ABND-RESP2CODE", 0);
        info.put("ABND-SQLCODE", 0);
        info.put("ABND-FREEFORM", failure + "EIBRESP=+00000036 RESP2=+00000000");
        task.link("ABNDPROC", new Commarea(info), 681);
        return new CicsAbend("HBNK", program);
    }

    static String latin1(byte[] b) {
        return new String(b, StandardCharsets.ISO_8859_1);
    }
}
