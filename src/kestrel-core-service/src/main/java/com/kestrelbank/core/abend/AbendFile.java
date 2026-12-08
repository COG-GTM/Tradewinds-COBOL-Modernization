package com.kestrelbank.core.abend;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * ABNDFILE: the VSAM KSDS of abend records keyed by ABND-VSAM-KEY (UTIME + task number).
 * Kept in memory for now; see the README "decisions" section.
 */
@Component
public class AbendFile {

    private final Map<String, byte[]> records = new LinkedHashMap<>();

    /** {@code EXEC CICS WRITE FILE('ABNDFILE')}; returns false (DUPREC) when the key exists. */
    public synchronized boolean write(String key, byte[] record) {
        if (records.containsKey(key)) {
            return false;
        }
        records.put(key, record);
        return true;
    }

    public synchronized List<byte[]> records() {
        return new ArrayList<>(records.values());
    }

    public synchronized void clear() {
        records.clear();
    }
}
