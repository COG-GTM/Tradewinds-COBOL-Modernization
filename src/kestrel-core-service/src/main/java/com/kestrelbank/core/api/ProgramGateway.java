package com.kestrelbank.core.api;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.kestrelbank.core.cics.CicsTaskRunner;
import com.kestrelbank.core.cics.Commarea;
import com.kestrelbank.core.cics.ProgramRegistry;
import com.kestrelbank.core.cics.ProgramResult;
import com.kestrelbank.core.cics.TaskEnvironment;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

/**
 * The only way the REST layer reaches business logic: runs a ported CICS program by name as its own
 * task through {@link CicsTaskRunner}, exactly as the Liberty resources LINKed to the COBOL programs.
 */
@Component
public class ProgramGateway {

    private final ProgramRegistry registry;
    private final CicsTaskRunner runner;
    private final Map<String, Map<String, Object>> layouts;
    private volatile Capture capture;

    public ProgramGateway(ProgramRegistry registry, CicsTaskRunner runner, ObjectMapper mapper) throws IOException {
        this.registry = registry;
        this.runner = runner;
        try (InputStream in = new ClassPathResource("kestrel-api/commareas.json").getInputStream()) {
            this.layouts = mapper.readValue(in, new TypeReference<>() {
            });
        }
    }

    /** A COMMAREA initialised from the program's copybook (spaces and zeros), ready for its inputs. */
    public Commarea commarea(String program) {
        return Commarea.copyOf(layouts.get(program));
    }

    /** Runs the program and returns its COMMAREA; an ABEND surfaces as {@link ProgramAbendException}. */
    public Commarea call(String program, Commarea commarea) {
        if (registry.find(program).isEmpty()) {
            throw new ProgramNotPortedException(program);
        }
        Capture active = capture;
        CicsTaskRunner.TaskOutcome outcome = active == null ? runner.run(program, commarea)
                : runner.run(program, commarea, active.env());
        if (active != null) {
            active.outcomes().add(outcome);
        }
        ProgramResult.Abend abend = outcome.result().abend();
        if (abend != null) {
            throw new ProgramAbendException(program, abend);
        }
        return outcome.result().commarea();
    }

    /** Parity support: runs {@code request} with a fixed task environment and returns the tasks it started. */
    List<CicsTaskRunner.TaskOutcome> capture(TaskEnvironment env, Runnable request) {
        Capture active = new Capture(env, Collections.synchronizedList(new ArrayList<>()));
        capture = active;
        try {
            request.run();
        } finally {
            capture = null;
        }
        return active.outcomes();
    }

    private record Capture(TaskEnvironment env, List<CicsTaskRunner.TaskOutcome> outcomes) {
    }

    public static class ProgramNotPortedException extends RuntimeException {
        public ProgramNotPortedException(String program) {
            super("Program " + program + " has no Java port yet");
        }
    }

    public static class ProgramAbendException extends RuntimeException {
        private final transient ProgramResult.Abend abend;

        public ProgramAbendException(String program, ProgramResult.Abend abend) {
            super("Program " + program + " abended with code " + abend.code());
            this.abend = abend;
        }

        public ProgramResult.Abend abend() {
            return abend;
        }
    }
}
