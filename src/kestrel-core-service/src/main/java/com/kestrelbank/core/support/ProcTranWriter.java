package com.kestrelbank.core.support;

import com.kestrelbank.core.data.ProcTran;
import com.kestrelbank.core.data.ProcTranRepository;
import java.math.BigDecimal;
import java.time.format.DateTimeFormatter;
import org.springframework.stereotype.Component;

/**
 * Writes a processed-transaction (PROCTRAN) row the way the COBOL programs do: eyecatcher
 * {@code PRTR}, date and time from the task clock (time as HHMMSS) and the task number as the
 * reference unless the caller supplies one.
 */
@Component
public class ProcTranWriter {

    private static final DateTimeFormatter HHMMSS = DateTimeFormatter.ofPattern("HHmmss");

    private final ProcTranRepository repository;

    public ProcTranWriter(ProcTranRepository repository) {
        this.repository = repository;
    }

    public ProcTran write(TaskClock clock, String sortcode, String accountNumber, String ref, String type,
            String description, BigDecimal amount) {
        ProcTran row = new ProcTran("PRTR", sortcode, accountNumber, clock.today(),
                clock.timeOfDay().format(HHMMSS), ref, type, description, amount);
        repository.insert(row);
        return row;
    }
}
