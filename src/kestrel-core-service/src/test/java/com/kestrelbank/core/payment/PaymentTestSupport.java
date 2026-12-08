package com.kestrelbank.core.payment;

import com.kestrelbank.core.cics.CicsTaskRunner;
import com.kestrelbank.core.cics.CicsTaskRunner.TaskOutcome;
import com.kestrelbank.core.cics.Commarea;
import com.kestrelbank.core.cics.TaskEnvironment;
import com.kestrelbank.core.data.Account;
import com.kestrelbank.core.data.AccountRepository;
import com.kestrelbank.core.data.ProcTran;
import com.kestrelbank.core.data.ProcTranRepository;
import com.kestrelbank.core.data.SeedLoader;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;

/** Runs payment programs as top-level CICS tasks on the canonical seed, as the legacy harness does. */
abstract class PaymentTestSupport {

    static final TaskEnvironment HARNESS_ENV = new TaskEnvironment(Instant.parse("2026-01-15T10:30:00Z"), 42, 100);

    @Autowired
    CicsTaskRunner runner;

    @Autowired
    SeedLoader seed;

    @Autowired
    AccountRepository accounts;

    @Autowired
    ProcTranRepository procTrans;

    int procTranRowsBefore;

    @BeforeEach
    void reseed() {
        seed.reset();
        procTranRowsBefore = procTrans.findAll().size();
    }

    @AfterEach
    void restoreSeed() {
        seed.reset();
    }

    TaskOutcome run(String program, Map<String, Object> commarea) {
        return runner.run(program, Commarea.copyOf(commarea), HARNESS_ENV);
    }

    Account account(int number) {
        return accounts.find("987654", String.format("%08d", number)).orElseThrow();
    }

    List<ProcTran> newProcTranRows() {
        List<ProcTran> all = procTrans.findAll();
        return all.subList(procTranRowsBefore, all.size());
    }

    static Map<String, Object> pay(int account, String amount, int facilityType) {
        Map<String, Object> origin = new LinkedHashMap<>();
        origin.put("COMM-APPLID", "");
        origin.put("COMM-USERID", "");
        origin.put("COMM-FACILITY-NAME", "");
        origin.put("COMM-NETWRK-ID", "");
        origin.put("COMM-FACILTYPE", facilityType);
        Map<String, Object> c = new LinkedHashMap<>();
        c.put("COMM-ACCNO", String.format("%08d", account));
        c.put("COMM-AMT", new BigDecimal(amount));
        c.put("COMM-SORTC", 0);
        c.put("COMM-AV-BAL", BigDecimal.ZERO);
        c.put("COMM-ACT-BAL", BigDecimal.ZERO);
        c.put("COMM-ORIGIN", origin);
        c.put("COMM-SUCCESS", "");
        c.put("COMM-FAIL-CODE", "");
        return c;
    }

    static Map<String, Object> transfer(int from, int to, String amount) {
        Map<String, Object> c = new LinkedHashMap<>();
        c.put("COMM-FACCNO", from);
        c.put("COMM-FSCODE", 987654);
        c.put("COMM-TACCNO", to);
        c.put("COMM-TSCODE", 987654);
        c.put("COMM-AMT", new BigDecimal(amount));
        c.put("COMM-FAVBAL", BigDecimal.ZERO);
        c.put("COMM-FACTBAL", BigDecimal.ZERO);
        c.put("COMM-TAVBAL", BigDecimal.ZERO);
        c.put("COMM-TACTBAL", BigDecimal.ZERO);
        c.put("COMM-FAIL-CODE", "");
        c.put("COMM-SUCCESS", "");
        return c;
    }
}
