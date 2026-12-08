package com.kestrelbank.core.bank;

import static org.assertj.core.api.Assertions.assertThat;

import com.kestrelbank.core.cics.Commarea;
import com.kestrelbank.core.cics.ProgramRequest;
import com.kestrelbank.core.cics.ProgramResult;
import java.util.Map;
import org.junit.jupiter.api.Test;

class GetSortcodeProgramTest {

    @Test
    void GETSCODE_returns_the_SORTCODE_copybook_literal_987654() {
        ProgramResult result = new GetSortcodeProgram()
                .execute(new ProgramRequest("GETSCODE", new Commarea().set("000000", "GETSORTCODEOperation",
                        "SORTCODE"), null));

        assertThat(result.commarea().asMap()).isEqualTo(Map.of("GETSORTCODEOperation", Map.of("SORTCODE", "987654")));
        assertThat(result.abend()).isNull();
    }
}
