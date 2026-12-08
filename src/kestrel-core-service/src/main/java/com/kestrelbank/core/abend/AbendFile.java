package com.kestrelbank.core.abend;

import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Component;

/**
 * ABNDFILE: abend records in write order. Kept in memory; like the legacy harness runtime
 * (which traces every {@code WRITE FILE('ABNDFILE')} and returns NORMAL) it does not model
 * DUPREC on a repeated ABND-VSAM-KEY.
 */
@Component
public class AbendFile {

    private final List<byte[]> records = new ArrayList<>();

    /** {@code EXEC CICS WRITE FILE('ABNDFILE') FROM(record)}. */
    public synchronized void write(byte[] record) {
        records.add(record);
    }

    public synchronized List<byte[]> records() {
        return new ArrayList<>(records);
    }

    public synchronized void clear() {
        records.clear();
    }
}
