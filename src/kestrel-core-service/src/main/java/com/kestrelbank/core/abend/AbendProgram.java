package com.kestrelbank.core.abend;

import com.kestrelbank.core.cics.CicsProgram;
import com.kestrelbank.core.cics.Commarea;
import com.kestrelbank.core.cics.ProgramRequest;
import com.kestrelbank.core.cics.ProgramResult;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * ABNDPROC: {@code MOVE DFHCOMMAREA TO WS-ABND-AREA}, {@code WRITE FILE('ABNDFILE')
 * FROM(WS-ABND-AREA) RIDFLD(ABND-VSAM-KEY)}; on a non-NORMAL response it DISPLAYs the error and
 * RETURNs. Either way the COMMAREA (copybook ABNDINFO) is returned unchanged and no abend is
 * raised. The written record is the COMMAREA image, traced like the legacy harness does.
 */
@Component
public class AbendProgram implements CicsProgram {

    private static final Logger LOG = LoggerFactory.getLogger(AbendProgram.class);
    private static final int TRACE_LIMIT = 500;

    private final AbendFile abendFile;

    public AbendProgram(AbendFile abendFile) {
        this.abendFile = abendFile;
    }

    @Override
    public String name() {
        return "ABNDPROC";
    }

    @Override
    public ProgramResult execute(ProgramRequest request) {
        Commarea commarea = request.commarea();
        byte[] record = record(commarea);
        String key = commarea.getString("ABND-VSAM-KEY", "ABND-UTIME-KEY") + "/"
                + commarea.getString("ABND-VSAM-KEY", "ABND-TASKNO-KEY");
        if (abendFile.write(key, record)) {
            request.task().event("ABNDFILE", name(), traceImage(record));
        } else {
            LOG.error("**** Unable to write to the file ABNDFILE !!! RESP=DUPREC key={}", key);
        }
        return new ProgramResult(commarea, null);
    }

    /**
     * ABNDINFO record image as the COMMAREA bytes the harness passes: ABND-UTIME-KEY S9(15) COMP-3,
     * ABND-TASKNO-KEY 9(4), alphanumerics blank-padded, and the three S9(8) codes as 8 zoned digits
     * with a trailing overpunch sign (the harness copybook codec does not model SIGN LEADING
     * SEPARATE), FREEFORM X(600).
     */
    static byte[] record(Commarea c) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        long utime = c.getNumber("ABND-VSAM-KEY", "ABND-UTIME-KEY").longValueExact();
        String packed = String.format("%015d", Math.abs(utime)) + (utime < 0 ? "d" : "c");
        for (int i = 0; i < packed.length(); i += 2) {
            out.write(Integer.parseInt(packed.substring(i, i + 2), 16));
        }
        zoned(out, c.getNumber("ABND-VSAM-KEY", "ABND-TASKNO-KEY").longValueExact(), 4);
        String[][] text = {{"ABND-APPLID", "8"}, {"ABND-TRANID", "4"}, {"ABND-DATE", "10"}, {"ABND-TIME", "8"},
            {"ABND-CODE", "4"}, {"ABND-PROGRAM", "8"}};
        for (String[] f : text) {
            alpha(out, c.getString(f[0]), Integer.parseInt(f[1]));
        }
        for (String f : new String[] {"ABND-RESPCODE", "ABND-RESP2CODE", "ABND-SQLCODE"}) {
            long v = c.getNumber(f).longValueExact();
            String digits = String.format("%08d", Math.abs(v));
            alpha(out, (v < 0 ? "-" : "+") + digits.substring(digits.length() - 8), 9);
        }
        alpha(out, c.getString("ABND-FREEFORM"), 600);
        return out.toByteArray();
    }

    private static void zoned(ByteArrayOutputStream out, long value, int size) {
        String digits = String.format("%0" + size + "d", Math.abs(value));
        byte[] b = digits.substring(digits.length() - size).getBytes(StandardCharsets.ISO_8859_1);
        if (value < 0) {
            b[size - 1] = (byte) (0x70 + (b[size - 1] - '0'));
        }
        out.writeBytes(b);
    }

    private static void alpha(ByteArrayOutputStream out, String value, int size) {
        byte[] b = String.format("%-" + size + "." + size + "s", value).getBytes(StandardCharsets.ISO_8859_1);
        out.writeBytes(b);
    }

    /** The harness's escaping of a binary record in the trace (cbsastub.c emit_value). */
    static String traceImage(byte[] data) {
        StringBuilder s = new StringBuilder();
        for (int i = 0; i < data.length && s.length() < TRACE_LIMIT; i++) {
            int c = data[i] & 0xff;
            if (c == '\\') {
                s.append("\\\\");
            } else if (c < 32 || c > 126) {
                s.append(String.format("\\x%02x", c));
            } else {
                s.append((char) c);
            }
        }
        return s.toString().replaceAll(" +$", "");
    }
}
