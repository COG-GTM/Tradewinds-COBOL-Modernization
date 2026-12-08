package com.kestrelbank.core.screen;

import com.kestrelbank.core.cics.CicsProgram;
import com.kestrelbank.core.cics.Commarea;
import com.kestrelbank.core.cics.ProgramRequest;
import com.kestrelbank.core.cics.ProgramResult;
import java.util.List;

/** A ported BMS screen program: one pseudo-conversational task driven by a {@link Terminal}. */
public abstract class ScreenProgram implements CicsProgram {

    /** Business programs this screen LINKs to (all must be ported for the screen to run). */
    public abstract List<String> links();

    abstract void converse(Terminal terminal);

    @Override
    public ProgramResult execute(ProgramRequest request) {
        Commarea input = request.commarea() == null ? Commarea.copyOf(java.util.Map.of()) : request.commarea();
        try {
            converse(new Terminal(request.task(), input));
        } catch (Terminal.Return done) {
            // EXEC CICS RETURN
        }
        return new ProgramResult(input, null);
    }
}
