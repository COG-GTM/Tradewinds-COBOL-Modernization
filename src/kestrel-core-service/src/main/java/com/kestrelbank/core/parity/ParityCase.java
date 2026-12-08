package com.kestrelbank.core.parity;

import java.util.List;
import java.util.Map;

/**
 * One parity case as sent by parity/parity.py: a legacy transcript's program, mode
 * ("link", "term", ...), transaction id (terminal cases), task environment, portable setup SQL and COMMAREA input (already
 * normalised to the full copybook structure the COBOL program receives).
 */
public record ParityCase(String id, String program, String mode, String transid, Map<String, String> env,
        List<String> setupSql, Map<String, Object> commareaIn) {
}
