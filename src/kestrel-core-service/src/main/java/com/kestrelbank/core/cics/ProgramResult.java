package com.kestrelbank.core.cics;

/** COMMAREA returned by a program and, when the task abended, the abend. */
public record ProgramResult(Commarea commarea, Abend abend) {

    /** Same shape as the transcript "abend" field: {"code": "SAME", "program": "XFRFUN"}. */
    public record Abend(String code, String program) {
    }
}
