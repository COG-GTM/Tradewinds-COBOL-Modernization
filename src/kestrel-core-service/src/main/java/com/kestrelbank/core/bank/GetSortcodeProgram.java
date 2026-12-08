package com.kestrelbank.core.bank;

import com.kestrelbank.core.cics.CicsProgram;
import com.kestrelbank.core.cics.Commarea;
import com.kestrelbank.core.cics.ProgramRequest;
import com.kestrelbank.core.cics.ProgramResult;
import com.kestrelbank.core.support.SortCode;
import org.springframework.stereotype.Component;

/**
 * GETSCODE: {@code MOVE LITERAL-SORTCODE TO SORTCODE OF DFHCOMMAREA} (copybook GETSCODE,
 * {@code SORTCODE PIC X(6)}), then RETURN.
 */
@Component
public class GetSortcodeProgram implements CicsProgram {

    @Override
    public String name() {
        return "GETSCODE";
    }

    @Override
    public ProgramResult execute(ProgramRequest request) {
        Commarea commarea = request.commarea();
        commarea.set(SortCode.VALUE, "GETSORTCODEOperation", "SORTCODE");
        return new ProgramResult(commarea, null);
    }
}
