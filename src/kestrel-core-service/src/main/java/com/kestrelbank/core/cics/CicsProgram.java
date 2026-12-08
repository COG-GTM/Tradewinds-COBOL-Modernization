package com.kestrelbank.core.cics;

/**
 * THE PORT SEAM: one implementation per legacy COBOL program.
 *
 * <p>Implementations are Spring beans (annotate with {@code @Component}) and are discovered by
 * {@link ProgramRegistry}. {@link #name()} is the 8-character CICS program name (e.g. "INQCUST").
 * The program reads and updates {@link ProgramRequest#commarea()} in place, exactly like a COBOL
 * program working on DFHCOMMAREA, and signals {@code EXEC CICS ABEND} by throwing {@link CicsAbend}.
 */
public interface CicsProgram {

    String name();

    ProgramResult execute(ProgramRequest request);
}
