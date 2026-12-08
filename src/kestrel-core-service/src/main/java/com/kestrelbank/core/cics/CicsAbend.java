package com.kestrelbank.core.cics;

/** {@code EXEC CICS ABEND ABCODE(code)}; the task's unit of work is rolled back. */
public class CicsAbend extends RuntimeException {

    private final String code;
    private final String program;

    public CicsAbend(String code, String program) {
        super("ABEND " + code + " in " + program);
        this.code = String.format("%-4.4s", code);
        this.program = program;
    }

    public String code() {
        return code;
    }

    public String program() {
        return program;
    }
}
