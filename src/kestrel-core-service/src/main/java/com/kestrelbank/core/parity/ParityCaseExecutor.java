package com.kestrelbank.core.parity;

import java.util.Map;

/**
 * Executes parity cases of one transcript mode. {@link LinkCaseExecutor} handles "link"
 * (program called with a COMMAREA); a screen port adds a bean for "term" in its own package.
 * A case whose mode has no executor, or whose program is not ported, is reported NOT_PORTED.
 */
public interface ParityCaseExecutor {

    String mode();

    boolean isPorted(ParityCase parityCase);

    /**
     * Runs the case against the already-seeded database and returns {@code commarea_out},
     * {@code abend} (null or {code, program}) and {@code events}.
     */
    Map<String, Object> execute(ParityCase parityCase);
}
