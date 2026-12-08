package com.kestrelbank.core.bank;

import com.kestrelbank.core.cics.CicsProgram;
import com.kestrelbank.core.cics.Commarea;
import com.kestrelbank.core.cics.ProgramRequest;
import com.kestrelbank.core.cics.ProgramResult;
import org.springframework.stereotype.Component;

/**
 * GETCOMPY: {@code MOVE 'CICS Bank Sample Application' TO COMPANY-NAME} (copybook GETCOMPY,
 * {@code company-name PIC X(40)}), then RETURN. The literal is the legacy behaviour and is kept
 * verbatim for parity.
 */
@Component
public class GetCompanyProgram implements CicsProgram {

    static final String COMPANY_NAME = "CICS Bank Sample Application";

    @Override
    public String name() {
        return "GETCOMPY";
    }

    @Override
    public ProgramResult execute(ProgramRequest request) {
        Commarea commarea = request.commarea();
        commarea.set(COMPANY_NAME, "GETCompanyOperation", "company-name");
        return new ProgramResult(commarea, null);
    }
}
