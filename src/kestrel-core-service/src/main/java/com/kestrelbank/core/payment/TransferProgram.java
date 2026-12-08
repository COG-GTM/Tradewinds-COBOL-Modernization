package com.kestrelbank.core.payment;

import com.kestrelbank.core.cics.CicsAbend;
import com.kestrelbank.core.cics.CicsProgram;
import com.kestrelbank.core.cics.Commarea;
import com.kestrelbank.core.cics.ProgramRequest;
import com.kestrelbank.core.cics.ProgramResult;
import com.kestrelbank.core.cics.TaskContext;
import com.kestrelbank.core.data.Account;
import com.kestrelbank.core.data.AccountRepository;
import com.kestrelbank.core.support.ProcTranWriter;
import com.kestrelbank.core.support.SortCode;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Locale;
import java.util.Optional;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Component;

/**
 * XFRFUN (copybook XFRFUN): transfer COMM-AMT from one account to another in one unit of work.
 * Amounts of zero or less fail with code 4; the same account on both sides abends SAME (after
 * LINKing ABNDPROC). Rows are updated lower account number first (lock ordering); a missing FROM
 * account fails with 1 and a missing TO account with 2, each backed out with SYNCPOINT ROLLBACK.
 * There is no funds or overdraft check. A successful transfer writes one TFR PROCTRAN row.
 * Each account row is ENQed (in the same lock order) before it is read, so the SELECT-then-UPDATE
 * cannot lose a concurrent task's balance change; the ENQs end with the unit of work.
 */
@Component
public class TransferProgram implements CicsProgram {

    private static final long ABSTIME_EPOCH_OFFSET_MS = 2_208_988_800_000L;
    private static final int ABNDINFO_LENGTH = 681;
    private static final String NO_RESP = " EIBRESP=+00000000 RESP2=+00000000";

    private final AccountRepository accounts;
    private final ProcTranWriter procTran;

    public TransferProgram(AccountRepository accounts, ProcTranWriter procTran) {
        this.accounts = accounts;
        this.procTran = procTran;
    }

    @Override
    public String name() {
        return "XFRFUN";
    }

    @Override
    public ProgramResult execute(ProgramRequest request) {
        Commarea c = request.commarea();
        TaskContext task = request.task();
        int sortcode = Integer.parseInt(SortCode.VALUE);
        c.set(sortcode, "COMM-FSCODE");
        c.set(sortcode, "COMM-TSCODE");

        BigDecimal amount = PackedMoney.of(c.getNumber("COMM-AMT"));
        if (amount.signum() <= 0) {
            c.set("N", "COMM-SUCCESS");
            c.set("4", "COMM-FAIL-CODE");
            return new ProgramResult(c, null);
        }

        // UPDATE-ACCOUNT-DB2 (UAD010)
        c.set("N", "COMM-SUCCESS");
        long from = c.getNumber("COMM-FACCNO").longValue();
        long to = c.getNumber("COMM-TACCNO").longValue();
        if (from == to) {
            abend(task, "SAME", "SAME", "UAD010 - Cannot transfer to the same account " + NO_RESP);
        }

        if (from < to) {
            updateFrom(task, c, from, amount);
            if (c.getString("COMM-SUCCESS").equals("Y")) {
                updateTo(task, c, to, amount);
                if (c.getString("COMM-SUCCESS").equals("N")) {
                    if (!c.getString("COMM-FAIL-CODE").equals("2")) {
                        throw new CicsAbend("TO  ", task.currentProgram());
                    }
                    task.rollback();
                    return new ProgramResult(c, null);
                }
            } else {
                if (!c.getString("COMM-FAIL-CODE").equals("1")) {
                    abend(task, "FROM", "FROM", "UAD010(3) - Error updating FROM account " + NO_RESP);
                }
                task.rollback();
                return new ProgramResult(c, null);
            }
        } else {
            updateTo(task, c, to, amount);
            if (c.getString("COMM-SUCCESS").equals("Y")) {
                updateFrom(task, c, from, amount);
                if (c.getString("COMM-SUCCESS").equals("N")) {
                    if (!c.getString("COMM-FAIL-CODE").equals("1")) {
                        abend(task, "FROM", "FROM", "UAD010(4) - Error updating FROM account " + NO_RESP);
                    }
                    task.rollback();
                    return new ProgramResult(c, null);
                }
            } else {
                if (!c.getString("COMM-FAIL-CODE").equals("2")) {
                    abend(task, "TO  ", "TO  ", "UAD010(6) - Error updating TO account " + NO_RESP);
                }
                task.rollback();
                return new ProgramResult(c, null);
            }
        }

        writeProcTran(task, c, from, to, amount);
        c.set("Y", "COMM-SUCCESS");
        return new ProgramResult(c, null);
    }

    /** UPDATE-ACCOUNT-DB2-FROM: debit both balances; 1 = not found, 3 = any other SQL failure. */
    private void updateFrom(TaskContext task, Commarea c, long number, BigDecimal amount) {
        Optional<Account> found;
        task.enq("ACCOUNT-" + SortCode.VALUE + "-" + String.format(Locale.ROOT, "%08d", number));
        try {
            found = accounts.find(SortCode.VALUE, String.format(Locale.ROOT, "%08d", number));
        } catch (DataAccessException e) {
            c.set("N", "COMM-SUCCESS");
            c.set("3", "COMM-FAIL-CODE");
            return;
        }
        if (found.isEmpty()) {
            c.set("N", "COMM-SUCCESS");
            c.set("1", "COMM-FAIL-CODE");
            return;
        }
        Account a = found.get();
        BigDecimal available = PackedMoney.of(a.availableBalance().subtract(amount));
        BigDecimal actual = PackedMoney.of(a.actualBalance().subtract(amount));
        if (!rewrite(a, available, actual)) {
            c.set("N", "COMM-SUCCESS");
            c.set("3", "COMM-FAIL-CODE");
            return;
        }
        c.set(available, "COMM-FAVBAL");
        c.set(actual, "COMM-FACTBAL");
        c.set("Y", "COMM-SUCCESS");
    }

    /**
     * UPDATE-ACCOUNT-DB2-TO: credit both balances. A missing account sets 2 and is rolled back here
     * (the caller rolls back again); other read failures abend RUF2, a failed UPDATE abends RUF3. The
     * legacy "timeout detected" freeform needs a DB2 timeout reason code (SQLERRD(3)), so here it stays blank.
     */
    private void updateTo(TaskContext task, Commarea c, long number, BigDecimal amount) {
        c.set("N", "COMM-SUCCESS");
        Optional<Account> found;
        task.enq("ACCOUNT-" + SortCode.VALUE + "-" + String.format(Locale.ROOT, "%08d", number));
        try {
            found = accounts.find(SortCode.VALUE, String.format(Locale.ROOT, "%08d", number));
        } catch (DataAccessException e) {
            c.set("3", "COMM-FAIL-CODE");
            abend(task, "RUF2", "RUF2", "");
            return;
        }
        if (found.isEmpty()) {
            c.set("2", "COMM-FAIL-CODE");
            task.rollback();
            return;
        }
        Account a = found.get();
        BigDecimal available = PackedMoney.of(a.availableBalance().add(amount));
        BigDecimal actual = PackedMoney.of(a.actualBalance().add(amount));
        if (!rewrite(a, available, actual)) {
            abend(task, "RUF2", "RUF3", "");
        }
        c.set(available, "COMM-TAVBAL");
        c.set(actual, "COMM-TACTBAL");
        c.set("Y", "COMM-SUCCESS");
    }

    private boolean rewrite(Account a, BigDecimal available, BigDecimal actual) {
        try {
            return accounts.update(new Account(a.eyecatcher(), a.customerNumber(), a.sortcode(), a.number(),
                    a.type(), a.interestRate(), a.opened(), a.overdraftLimit(), a.lastStatement(),
                    a.nextStatement(), available, actual)) == 1;
        } catch (DataAccessException e) {
            return false;
        }
    }

    /** WRITE-TO-PROCTRAN-DB2: TFR row on the FROM account; description 'TRANSFER' + TO sort code + account. */
    private void writeProcTran(TaskContext task, Commarea c, long from, long to, BigDecimal amount) {
        String description = String.format(Locale.ROOT, "%-26s%06d%08d", "TRANSFER",
                c.getNumber("COMM-TSCODE").longValue() % 1_000_000, to % 100_000_000);
        try {
            procTran.write(task.clock(), String.format(Locale.ROOT, "%06d", c.getNumber("COMM-FSCODE").longValue() % 1_000_000),
                    String.format(Locale.ROOT, "%08d", from % 100_000_000),
                    String.format(Locale.ROOT, "%012d", task.taskNumber() % 1_000_000_000_000L), "TFR", description, amount);
        } catch (DataAccessException e) {
            abend(task, "WPCD", "WPCD", "WTPD010 - Unable to WRITE to PROCTRAN DB2 datastore. Data="
                    + ".Data inconsistency, data UPDATED on ACCOUNT file" + NO_RESP);
        }
    }

    /**
     * The legacy abend sequence: fill ABNDINFO (ASKTIME ABSTIME as the key, FORMATTIME DDMMYYYY with
     * '/', time built as HH:MM:MM exactly as the COBOL STRING does), LINK ABNDPROC, then ABEND.
     */
    private void abend(TaskContext task, String recordedCode, String abendCode, String freeform) {
        LocalDateTime now = task.clock().localNow();
        Map<String, Object> key = new LinkedHashMap<>();
        key.put("ABND-UTIME-KEY", task.clock().now().toEpochMilli() + ABSTIME_EPOCH_OFFSET_MS);
        key.put("ABND-TASKNO-KEY", task.taskNumber() % 10_000);
        Map<String, Object> info = new LinkedHashMap<>();
        info.put("ABND-VSAM-KEY", key);
        info.put("ABND-APPLID", "CBSAHARN");
        info.put("ABND-TRANID", "CBSA");
        info.put("ABND-DATE", now.format(DateTimeFormatter.ofPattern("dd/MM/yyyy")));
        info.put("ABND-TIME", now.format(DateTimeFormatter.ofPattern("HH:mm:mm")));
        info.put("ABND-CODE", recordedCode);
        info.put("ABND-PROGRAM", task.currentProgram());
        info.put("ABND-RESPCODE", 0);
        info.put("ABND-RESP2CODE", 0);
        info.put("ABND-SQLCODE", 0);
        info.put("ABND-FREEFORM", freeform);
        task.link("ABNDPROC", new Commarea(info), ABNDINFO_LENGTH);
        throw new CicsAbend(abendCode, task.currentProgram());
    }
}
