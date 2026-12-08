package com.kestrelbank.core.cics;

/** The COMMAREA passed to a program plus the CICS task it runs in. */
public record ProgramRequest(String program, Commarea commarea, TaskContext task) {
}
