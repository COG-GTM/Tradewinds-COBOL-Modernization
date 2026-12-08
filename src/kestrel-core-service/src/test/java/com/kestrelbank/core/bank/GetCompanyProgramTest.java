package com.kestrelbank.core.bank;

import static org.assertj.core.api.Assertions.assertThat;

import com.kestrelbank.core.cics.Commarea;
import com.kestrelbank.core.cics.ProgramRequest;
import com.kestrelbank.core.cics.ProgramResult;
import java.util.Map;
import org.junit.jupiter.api.Test;

class GetCompanyProgramTest {

    private final GetCompanyProgram program = new GetCompanyProgram();

    @Test
    void GETCOMPY_moves_the_literal_company_name_into_COMPANY_NAME() {
        ProgramResult result = program.execute(new ProgramRequest("GETCOMPY", new Commarea(), null));

        assertThat(result.commarea().asMap())
                .isEqualTo(Map.of("GETCompanyOperation", Map.of("company-name", "CICS Bank Sample Application")));
        assertThat(result.abend()).isNull();
    }

    @Test
    void GETCOMPY_overwrites_whatever_the_caller_passed_in_COMPANY_NAME() {
        Commarea in = new Commarea().set("anything", "GETCompanyOperation", "company-name");

        ProgramResult result = program.execute(new ProgramRequest("GETCOMPY", in, null));

        assertThat(result.commarea().getString("GETCompanyOperation", "company-name"))
                .isEqualTo("CICS Bank Sample Application");
    }
}
